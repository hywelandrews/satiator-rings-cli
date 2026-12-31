package com.owlandrews.satiator.rings.cli

import munit.FunSuite

import java.awt.image.BufferedImage

class BoxArtResizeSuite extends FunSuite {

  private def sampleImage: BufferedImage =
    new BufferedImage(120, 120, BufferedImage.TYPE_INT_ARGB)

  test("resizes J region cover to 80x80") {
    val resized = BoxArt.resize(sampleImage, "J")
    assert(resized.isDefined)
    assertEquals(resized.get.getWidth(null), 80)
    assertEquals(resized.get.getHeight(null), 80)
  }

  test("resizes U and T region covers to 64x100") {
    List("U", "T").foreach { region =>
      val resized = BoxArt.resize(sampleImage, region)
      assert(resized.isDefined, s"Expected Some for region $region")
      assertEquals(resized.get.getWidth(null), 64)
      assertEquals(resized.get.getHeight(null), 100)
    }
  }

  test("resizes B, K, A, E, L region covers to 80x80") {
    List("B", "K", "A", "E", "L").foreach { region =>
      val resized = BoxArt.resize(sampleImage, region)
      assert(resized.isDefined, s"Expected Some for region $region")
      assertEquals(resized.get.getWidth(null), 80)
      assertEquals(resized.get.getHeight(null), 80)
    }
  }

  test("returns None for unknown region X and documents empty string matching universalAreaCode") {
    assertEquals(BoxArt.resize(sampleImage, "X"), None)
    // Documented current behaviour: String.contains("") is true, so "" matches
    // CDImages.universalAreaCode.contains(region) and resizes to 80x80 instead of returning None.
    val emptyRegion = BoxArt.resize(sampleImage, "")
    assert(emptyRegion.isDefined)
    assertEquals(emptyRegion.get.getWidth(null), 80)
    assertEquals(emptyRegion.get.getHeight(null), 80)
  }
}
