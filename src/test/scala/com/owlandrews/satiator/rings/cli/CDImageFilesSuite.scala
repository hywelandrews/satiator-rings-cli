package com.owlandrews.satiator.rings.cli

import cats.effect.unsafe.implicits.global
import munit.FunSuite

import java.nio.charset.StandardCharsets
import java.nio.file.Files

class CDImageFilesSuite extends FunSuite with TempDirSupport {

  private def writeValidBin(path: java.nio.file.Path, productNumber: String): Unit = {
    val bytes = Array.fill[Byte](256)(' '.toByte)
    def put(offset: Int, value: String): Unit = {
      val encoded = value.getBytes(StandardCharsets.US_ASCII)
      System.arraycopy(encoded, 0, bytes, offset, encoded.length)
    }
    put(16, "SEGA SEGASATURN")
    put(33, "SEGA TP")
    put(48, productNumber)
    put(59, "1.000")
    put(80, "U")
    Files.write(path, bytes)
    ()
  }

  test("getFiles recurses into nested directories and collects only .bin/.img/.iso") {
    withTempDir("cdimage-files-") { dir =>
      val sub1 = Files.createDirectory(dir.resolve("game1"))
      val sub2 = Files.createDirectories(dir.resolve("nested/game2"))

      val bin = Files.write(sub1.resolve("disc1.bin"), Array.emptyByteArray)
      val img = Files.write(sub2.resolve("disc2.img"), Array.emptyByteArray)
      val iso = Files.write(dir.resolve("disc3.iso"), Array.emptyByteArray)
      Files.write(sub1.resolve("disc1.cue"), Array.emptyByteArray)
      Files.write(dir.resolve("readme.txt"), Array.emptyByteArray)

      val found = CDImages.getFiles(dir.toFile, List.empty).map(_.toPath).toSet
      assertEquals(found, Set(bin, img, iso))
    }
  }

  test("CDImages.open over a mixed folder yields only valid .bin entries") {
    withTempDir("cdimage-files-") { dir =>
      val validBin = dir.resolve("saturn.bin")
      writeValidBin(validBin, "MK-81009")
      Files.write(dir.resolve("saturn.cue"), Array.emptyByteArray)
      Files.write(dir.resolve("other.img"), Array.emptyByteArray)
      Files.write(dir.resolve("other.iso"), Array.emptyByteArray)
      Files.write(dir.resolve("notes.txt"), Array.emptyByteArray)

      val opened = CDImages.open(dir.toString).unsafeRunSync()
      assertEquals(opened.map(_.path), List(validBin))
      assertEquals(opened.map(_.ipBin.productNumber), List("MK-81009"))
    }
  }

  test("CDImages.open on a folder containing only .img and .iso yields an empty list") {
    withTempDir("cdimage-files-") { dir =>
      Files.write(dir.resolve("disc1.img"), Array.emptyByteArray)
      Files.write(dir.resolve("disc2.iso"), Array.emptyByteArray)

      val opened = CDImages.open(dir.toString).unsafeRunSync()
      assertEquals(opened, List.empty[CDImage])
    }
  }

  test("CDImages.open filters out an invalid .bin without throwing") {
    withTempDir("cdimage-files-") { dir =>
      val validBin = dir.resolve("valid.bin")
      writeValidBin(validBin, "T-1234H")
      Files.write(dir.resolve("corrupt.bin"), Array[Byte](1, 2, 3))

      val opened = CDImages.open(dir.toString).unsafeRunSync()
      assertEquals(opened.map(_.path), List(validBin))
    }
  }
}
