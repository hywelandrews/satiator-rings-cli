package com.owlandrews.satiator.rings.cli

import cats.effect.IO

import java.io.File
import java.nio.channels.Channels
import java.nio.file.{ Files, Path }
import scala.util.{ Failure, Success, Try, Using }

case class CDImage(path: Path, ipBin: IpBin)

case class IpBin(
    hardwareId: String,
    makerId: String,
    productNumber: String,
    version: String,
    area: String
) {
  override def toString =
    s"Hardware Id: $hardwareId Maker Id: $makerId Product number: $productNumber Version: $version Area: $area"
}

trait CDImageOps {
  def open(file: File): Try[CDImage]
}

class CDImageBin extends CDImageOps {

  private val validHardwareId = "SEGA SEGASATURN"
  private val headerReadSize  = 256
  private val minHeaderBytes  = 90

  override def open(file: File): Try[CDImage] = {
    val path = file.toPath

    Using.Manager { use =>
      val channel   = use(Files.newByteChannel(path))
      val inputFile = use(Channels.newInputStream(channel))
      val buffer    = new Array[Byte](headerReadSize)
      var offset    = 0
      var eof       = false
      while (offset < buffer.length && !eof) {
        val read = inputFile.read(buffer, offset, buffer.length - offset)
        if (read == -1) eof = true
        else offset += read
      }

      if (offset < minHeaderBytes) {
        Failure(
          new IllegalArgumentException(
            s"Invalid sega saturn binary image ${file.getName}, expected at least $minHeaderBytes bytes but read $offset"
          )
        )
      } else {
        val imageData     = buffer.take(offset)
        val hardwareId    = imageData.slice(16, 32).map(b => (b & 0xff).toChar).mkString.trim
        val makerId       = imageData.slice(33, 47).map(b => (b & 0xff).toChar).mkString.trim
        val productNumber = imageData.slice(48, 58).map(b => (b & 0xff).toChar).mkString.trim
        val version       = imageData.slice(59, 64).map(b => (b & 0xff).toChar).mkString.trim
        val area          = imageData.slice(80, 90).map(b => (b & 0xff).toChar).mkString.trim
        if (hardwareId == validHardwareId)
          Success(CDImage(path, IpBin(hardwareId, makerId, productNumber, version, area)))
        else
          Failure(
            new IllegalArgumentException(
              s"Invalid sega saturn binary image, found incorrect hardware Id: $hardwareId"
            )
          )
      }
    }.flatten
  }
}

object CDImages {

  val universalAreaCode           = "JTUBKAEL"
  private val validCdImageFormats = List(".bin", ".img", ".iso")
  private val cdImageBin          = new CDImageBin

  def open(folder: String): IO[List[CDImage]] =
    for {
      _ <- IO(
        App.logger
          .info(s"Scanning for valid cd image files")
      )
      files <- IO(getFiles(new File(folder), List.empty[File]))
      _ <- IO(
        App.logger
          .info(s"Found ${files.length} images, loading IP.BIN...")
      )
    } yield files.collect {
      case bin if bin.getName.endsWith(".bin") =>
        (cdImageBin.open(bin) match {
          case s @ Success(_) => s
          case x @ Failure(error) =>
            App.logger.warn(s"Unable to open file ${bin.getName} ${error.getMessage}")
            x
        }).toOption
    }.flatten

  def getFiles(dir: File, fileList: List[File]): List[File] = {
    val tmp = Option(dir.listFiles()).toList.flatten
    val res =
      for (f <- tmp)
        yield
          if (f.isDirectory)
            getFiles(f, fileList)
          else if (f.isFile && validCdImageFormats.exists(f.getName.endsWith)) {
            fileList ::: List(f)
          } else {
            fileList
          }
    res.flatten
  }
}
