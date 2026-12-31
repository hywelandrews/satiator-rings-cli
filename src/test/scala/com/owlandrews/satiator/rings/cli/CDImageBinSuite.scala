package com.owlandrews.satiator.rings.cli

import munit.FunSuite

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import scala.util.{ Failure, Success }

class CDImageBinSuite extends FunSuite with TempDirSupport {

  private val cdImageBin = new CDImageBin

  private def buildIpBin(
      size: Int = 256,
      hardwareId: String = "SEGA SEGASATURN",
      makerId: String = "SEGA TP",
      productNumber: String = "MK-81009",
      version: String = "1.000",
      area: String = "U"
  ): Array[Byte] = {
    val bytes = Array.fill[Byte](size)(' '.toByte)
    def put(offset: Int, value: String): Unit = {
      val encoded = value.getBytes(StandardCharsets.US_ASCII)
      System.arraycopy(encoded, 0, bytes, offset, math.min(encoded.length, size - offset))
    }
    put(16, hardwareId)
    put(33, makerId)
    put(48, productNumber)
    put(59, version)
    put(80, area)
    bytes
  }

  test("opens a valid 256-byte IP.BIN fixture with exact header fields") {
    withTempDir("cdimage-bin-") { dir =>
      val bin = dir.resolve("valid.bin")
      Files.write(
        bin,
        buildIpBin(
          productNumber = "T-8101G",
          version = "V1.02",
          area = "JTUBKAEL"
        )
      )

      cdImageBin.open(bin.toFile) match {
        case Success(cd) =>
          assertEquals(cd.path, bin)
          assertEquals(cd.ipBin.hardwareId, "SEGA SEGASATURN")
          assertEquals(cd.ipBin.productNumber, "T-8101G")
          assertEquals(cd.ipBin.version, "V1.02")
          assertEquals(cd.ipBin.area, "JTUBKAEL")
        case Failure(err) =>
          fail(s"Expected Success, got Failure($err)")
      }
    }
  }

  test("fails with IllegalArgumentException containing offending id when hardware id is wrong") {
    withTempDir("cdimage-bin-") { dir =>
      val bin = dir.resolve("bad-hw.bin")
      Files.write(bin, buildIpBin(hardwareId = "WRONG HARDWARE"))

      cdImageBin.open(bin.toFile) match {
        case Failure(err: IllegalArgumentException) =>
          assert(
            err.getMessage.contains("WRONG HARDWARE"),
            s"Expected message to contain offending id, got: ${err.getMessage}"
          )
        case other =>
          fail(s"Expected Failure(IllegalArgumentException), got: $other")
      }
    }
  }

  test("fails cleanly on a 3-byte file with clear message and no '?' garbage") {
    withTempDir("cdimage-bin-") { dir =>
      val bin = dir.resolve("tiny.bin")
      Files.write(bin, Array[Byte](1, 2, 3))

      cdImageBin.open(bin.toFile) match {
        case Failure(err) =>
          val msg = err.getMessage
          assert(!msg.contains("?"), s"Unexpected '?' in failure message: $msg")
          assert(msg.contains("tiny.bin"), s"Expected filename in message: $msg")
          assert(msg.contains("3"), s"Expected byte count in message: $msg")
        case Success(cd) =>
          fail(s"Expected Failure for 3-byte file, got Success($cd)")
      }
    }
  }

  test("opens a header-only short file (>= 90 bytes) with valid header") {
    withTempDir("cdimage-bin-") { dir =>
      val bin = dir.resolve("header-only.bin")
      Files.write(
        bin,
        buildIpBin(
          size = 90,
          productNumber = "GS-9001",
          version = "V1.00",
          area = "J"
        )
      )

      cdImageBin.open(bin.toFile) match {
        case Success(cd) =>
          assertEquals(cd.ipBin.productNumber, "GS-9001")
          assertEquals(cd.ipBin.version, "V1.00")
          assertEquals(cd.ipBin.area, "J")
        case Failure(err) =>
          fail(s"Expected Success for 90-byte valid header, got Failure($err)")
      }
    }
  }

  test("returns Failure without throwing for a nonexistent path") {
    withTempDir("cdimage-bin-") { dir =>
      val missing = dir.resolve("does-not-exist.bin")
      val result  = cdImageBin.open(missing.toFile)
      assert(result.isFailure, s"Expected Failure for missing path, got $result")
    }
  }
}
