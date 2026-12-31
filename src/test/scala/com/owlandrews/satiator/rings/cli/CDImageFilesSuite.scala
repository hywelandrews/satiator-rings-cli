package com.owlandrews.satiator.rings.cli

import cats.effect.unsafe.implicits.global
import ch.qos.logback.classic.{ Level, Logger => LogbackLogger }
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import munit.FunSuite

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import scala.jdk.CollectionConverters._

class CDImageFilesSuite extends FunSuite with TempDirSupport {

  private def writeValidBin(
      path: java.nio.file.Path,
      productNumber: String,
      area: String = "U"
  ): Unit = {
    val bytes = Array.fill[Byte](256)(' '.toByte)
    def put(offset: Int, value: String): Unit = {
      val encoded = value.getBytes(StandardCharsets.US_ASCII)
      System.arraycopy(encoded, 0, bytes, offset, encoded.length)
    }
    put(16, "SEGA SEGASATURN")
    put(33, "SEGA TP")
    put(48, productNumber)
    put(59, "1.000")
    put(80, area)
    Files.write(path, bytes)
    ()
  }

  private def writeValidCookedIso(
      path: java.nio.file.Path,
      productNumber: String,
      area: String
  ): Unit = {
    val bytes = Array.fill[Byte](2048)(' '.toByte)
    def put(offset: Int, value: String): Unit = {
      val encoded = value.getBytes(StandardCharsets.US_ASCII)
      System.arraycopy(encoded, 0, bytes, offset, encoded.length)
    }
    put(0, "SEGA SEGASATURN")
    put(16, "SEGA ENTERPRISES")
    put(32, productNumber)
    put(43, "1.000")
    put(64, area)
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

  test("CDImages.open parses every supported format in a mixed folder") {
    withTempDir("cdimage-files-") { dir =>
      val bin = dir.resolve("saturn.bin")
      val img = dir.resolve("saturn.img")
      val iso = dir.resolve("saturn.iso")
      writeValidBin(bin, "MK-81009")
      writeValidBin(img, "T-8101G")
      writeValidCookedIso(iso, "GS-9001", "J")
      Files.write(dir.resolve("saturn.cue"), Array.emptyByteArray)
      Files.write(dir.resolve("notes.txt"), Array.emptyByteArray)

      val opened = CDImages.open(dir.toString).unsafeRunSync()
      assertEquals(opened.map(_.path).toSet, Set(bin, img, iso))
      assertEquals(
        opened.map(_.ipBin.productNumber).toSet,
        Set("MK-81009", "T-8101G", "GS-9001")
      )
    }
  }

  test("CDImages.open on a folder containing only .img and .iso parses both") {
    withTempDir("cdimage-files-") { dir =>
      val img = dir.resolve("disc1.img")
      val iso = dir.resolve("disc2.iso")
      writeValidBin(img, "MK-81009")
      writeValidCookedIso(iso, "GS-9001", "J")

      val opened = CDImages.open(dir.toString).unsafeRunSync()
      assertEquals(opened.map(_.path).toSet, Set(img, iso))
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

  test("CDImages.open opens a valid .img file and parses productNumber and area") {
    withTempDir("cdimage-files-") { dir =>
      val validImg = dir.resolve("saturn.img")
      writeValidBin(validImg, "GS-9047", area = "J")

      val opened = CDImages.open(dir.toString).unsafeRunSync()
      assertEquals(opened.map(_.path), List(validImg))
      assertEquals(opened.map(_.ipBin.productNumber), List("GS-9047"))
      assertEquals(opened.map(_.ipBin.area), List("J"))
    }
  }

  test("CDImages.open opens a valid 2048-byte cooked .iso file and parses productNumber and area") {
    withTempDir("cdimage-files-") { dir =>
      val validIso = dir.resolve("saturn.iso")
      writeValidCookedIso(validIso, "T-8101G", area = "U")

      val opened = CDImages.open(dir.toString).unsafeRunSync()
      assertEquals(opened.map(_.path), List(validIso))
      assertEquals(opened.map(_.ipBin.productNumber), List("T-8101G"))
      assertEquals(opened.map(_.ipBin.area), List("U"))
    }
  }

  test("CDImages.open over a mixed folder yields all supported formats matching getFiles") {
    withTempDir("cdimage-files-") { dir =>
      val sub1 = Files.createDirectory(dir.resolve("game1"))
      val sub2 = Files.createDirectory(dir.resolve("game2"))

      val bin = sub1.resolve("disc1.bin")
      val img = sub2.resolve("disc2.img")
      val iso = dir.resolve("disc3.iso")
      writeValidBin(bin, "MK-81009", area = "U")
      writeValidBin(img, "GS-9047", area = "J")
      writeValidCookedIso(iso, "T-15005H", area = "E")
      Files.write(sub1.resolve("disc1.cue"), Array.emptyByteArray)
      Files.write(dir.resolve("notes.txt"), Array.emptyByteArray)

      val scanned = CDImages.getFiles(dir.toFile, List.empty).map(_.toPath)
      val opened  = CDImages.open(dir.toString).unsafeRunSync()

      assertEquals(scanned.toSet, Set(bin, img, iso))
      assertEquals(opened.size, scanned.size)
      assertEquals(
        opened.map(cd => (cd.path, cd.ipBin.productNumber, cd.ipBin.area)).toSet,
        Set(
          (bin, "MK-81009", "U"),
          (img, "GS-9047", "J"),
          (iso, "T-15005H", "E")
        )
      )
    }
  }

  test("CDImages.open filters out .img and .iso with garbage headers without throwing") {
    withTempDir("cdimage-files-") { dir =>
      val validBin = dir.resolve("valid.bin")
      writeValidBin(validBin, "T-1234H", area = "J")
      Files.write(dir.resolve("garbage.img"), Array.fill[Byte](256)('G'.toByte))
      Files.write(dir.resolve("garbage.iso"), Array.fill[Byte](2048)('G'.toByte))

      val opened = CDImages.open(dir.toString).unsafeRunSync()
      assertEquals(opened.map(_.path), List(validBin))
    }
  }

  test(
    "every file returned by CDImages.getFiles is either parsed or explicitly logged as rejected"
  ) {
    withTempDir("cdimage-files-") { dir =>
      val validBin   = dir.resolve("valid.bin")
      val validImg   = dir.resolve("valid.img")
      val validIso   = dir.resolve("valid.iso")
      val invalidBin = dir.resolve("invalid.bin")
      val invalidImg = dir.resolve("invalid.img")
      val invalidIso = dir.resolve("invalid.iso")

      writeValidBin(validBin, "MK-81009", area = "U")
      writeValidBin(validImg, "GS-9047", area = "J")
      writeValidCookedIso(validIso, "T-8101G", area = "E")
      Files.write(invalidBin, Array[Byte](1, 2, 3))
      Files.write(invalidImg, Array.fill[Byte](256)('X'.toByte))
      Files.write(invalidIso, Array.fill[Byte](2048)('Y'.toByte))
      Files.write(dir.resolve("ignored.cue"), Array.emptyByteArray)
      Files.write(dir.resolve("ignored.txt"), Array.emptyByteArray)

      val logbackLogger = App.logger.underlying.asInstanceOf[LogbackLogger]
      val appender      = new ListAppender[ILoggingEvent]()
      appender.start()
      logbackLogger.addAppender(appender)

      val (scanned, opened, warnMessages) =
        try {
          val s = CDImages.getFiles(dir.toFile, List.empty).map(_.toPath).toSet
          val o = CDImages.open(dir.toString).unsafeRunSync()
          val warns = appender.list.asScala.toList
            .filter(_.getLevel == Level.WARN)
            .map(_.getFormattedMessage)
          (s, o, warns)
        } finally {
          logbackLogger.detachAppender(appender)
          appender.stop()
        }

      val openedPaths   = opened.map(_.path).toSet
      val rejectedPaths = scanned -- openedPaths

      assertEquals(openedPaths, Set(validBin, validImg, validIso))
      assertEquals(rejectedPaths, Set(invalidBin, invalidImg, invalidIso))
      assertEquals(opened.size + rejectedPaths.size, scanned.size)
      rejectedPaths.foreach { path =>
        val name = path.getFileName.toString
        assert(
          warnMessages.exists(msg => msg.contains("Unable to open file") && msg.contains(name)),
          s"Expected WARN log for rejected file $name, got: $warnMessages"
        )
      }
    }
  }
}
