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

  private val validHardwareId      = "SEGA SEGASATURN"
  private val headerReadSize       = 256
  private val minHeaderBytes       = 90
  private val rawSectorHeaderBytes = 16
  // 2352-byte raw sector images (.bin/.img) prepend a 16-byte sync/header before IP.BIN,
  // whereas 2048-byte cooked .iso images begin with IP.BIN at byte 0. Try raw first.
  private val ipBinBaseOffsets = List(rawSectorHeaderBytes, 0)

  private def readField(imageData: Array[Byte], from: Int, until: Int): String =
    imageData.slice(from, until).map(b => (b & 0xff).toChar).mkString.trim

  private def parseAtBase(path: Path, imageData: Array[Byte], base: Int): Option[CDImage] = {
    val hardwareId = readField(imageData, base, base + 16)
    if (hardwareId == validHardwareId) {
      val makerId       = readField(imageData, base + 17, base + 31)
      val productNumber = readField(imageData, base + 32, base + 42)
      val version       = readField(imageData, base + 43, base + 48)
      val area          = readField(imageData, base + 64, base + 74)
      Some(CDImage(path, IpBin(hardwareId, makerId, productNumber, version, area)))
    } else {
      None
    }
  }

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
        val imageData = buffer.take(offset)
        val matched = ipBinBaseOffsets.iterator
          .map(base => parseAtBase(path, imageData, base))
          .collectFirst { case Some(cdImage) => cdImage }

        matched match {
          case Some(cdImage) => Success(cdImage)
          case None =>
            val rawHardwareId =
              readField(imageData, rawSectorHeaderBytes, rawSectorHeaderBytes + 16)
            Failure(
              new IllegalArgumentException(
                s"Invalid sega saturn binary image, found incorrect hardware Id: $rawHardwareId"
              )
            )
        }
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
    } yield files.flatMap { imageFile =>
      (cdImageBin.open(imageFile) match {
        case s @ Success(_) => s
        case x @ Failure(error) =>
          App.logger.warn(s"Unable to open file ${imageFile.getName} ${error.getMessage}")
          x
      }).toOption
    }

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
