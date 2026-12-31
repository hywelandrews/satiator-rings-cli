package com.owlandrews.satiator.rings.cli

import cats.effect.unsafe.implicits.global
import munit.FunSuite

import java.awt.Color
import java.awt.image.BufferedImage
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import javax.imageio.ImageIO

class BoxArtFilesSuite extends FunSuite with TempDirSupport {

  private def sampleImage(width: Int = 80, height: Int = 80): BufferedImage = {
    val img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    val g   = img.createGraphics()
    g.setColor(Color.BLUE)
    g.fillRect(0, 0, width, height)
    g.dispose()
    img
  }

  test("BoxArt.open returns an empty map for a missing folder") {
    withTempDir("boxart-files-") { dir =>
      val missing = dir.resolve("missing-covers")
      val loaded  = BoxArt.open(missing.toString).unsafeRunSync()
      assertEquals(loaded, Map.empty[String, java.awt.Image])
    }
  }

  test("BoxArt.open skips corrupt .jpg without NPE and still loads valid covers") {
    withTempDir("boxart-files-") { dir =>
      Files.write(dir.resolve("corrupt.jpg"), "not a real jpeg".getBytes(StandardCharsets.UTF_8))
      ImageIO.write(sampleImage(), "png", dir.resolve("MK-81009.png").toFile)

      val loaded = BoxArt.open(dir.toString).unsafeRunSync()
      assertEquals(loaded.keySet, Set("MK-81009.png"))
    }
  }

  test("BoxArt.open decodes .tga covers via the imageio-tga SPI") {
    withTempDir("boxart-files-") { dir =>
      val tgaPath = dir.resolve("GS-9001.tga")
      assert(ImageIO.write(sampleImage(64, 100), "TGA", tgaPath.toFile))
      ImageIO.write(sampleImage(), "png", dir.resolve("MK-81009.png").toFile)

      // .tga is in validImageFormats and the --covers help text; imageio-tga registers an
      // ImageIO SPI, so all four advertised formats decode through the same path.
      val loaded = BoxArt.open(dir.toString).unsafeRunSync()
      assertEquals(loaded.keySet, Set("GS-9001.tga", "MK-81009.png"))
      assertEquals(loaded("GS-9001.tga").getWidth(null), 64)
      assertEquals(loaded("GS-9001.tga").getHeight(null), 100)
    }
  }

  test("BoxArt.exists is per directory: one BOX.TGA matches every .bin in the same folder") {
    withTempDir("boxart-files-") { dir =>
      val bin1 = Files.write(dir.resolve("disc1.bin"), Array.emptyByteArray)
      val bin2 = Files.write(dir.resolve("disc2.bin"), Array.emptyByteArray)

      assert(!BoxArt.exists(bin1))
      assert(!BoxArt.exists(bin2))

      Files.write(dir.resolve("BOX.TGA"), Array.emptyByteArray)

      // Current design checks for BOX.TGA in the .bin's parent directory,
      // meaning one cover suppresses every game stored in that same folder.
      assert(BoxArt.exists(bin1))
      assert(BoxArt.exists(bin2))
    }
  }

  test("BoxArt.save writes BOX.TGA beside the .bin and returns true") {
    withTempDir("boxart-files-") { dir =>
      val bin   = Files.write(dir.resolve("game.bin"), Array.emptyByteArray)
      val saved = BoxArt.save(sampleImage(64, 100), bin)

      assert(saved)
      val boxFile = dir.resolve("BOX.TGA").toFile
      assert(boxFile.exists())
      val roundTrip = ImageIO.read(boxFile)
      assert(roundTrip != null)
      assertEquals(roundTrip.getWidth, 64)
      assertEquals(roundTrip.getHeight, 100)
    }
  }

  test("BoxArt.save returns false without throwing when target is not writable") {
    withTempDir("boxart-files-") { dir =>
      val targetDir = Files.createDirectory(dir.resolve("readonly"))
      targetDir.toFile.setWritable(false)
      val bin = targetDir.resolve("game.bin")

      if (!Files.isWritable(targetDir)) {
        assert(!BoxArt.save(sampleImage(), bin))
      } else {
        // Running as root bypasses POSIX directory write bits; verify the failure path
        // by making BOX.TGA an un-deletable non-empty directory instead.
        val boxDir = Files.createDirectory(targetDir.resolve("BOX.TGA"))
        Files.write(boxDir.resolve("keep"), Array[Byte](1))
        assert(!BoxArt.save(sampleImage(), bin))
      }
    }
  }
}
