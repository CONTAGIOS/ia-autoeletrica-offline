package io.github.contagios.iaauto

import org.junit.Assert.assertEquals
import org.junit.Test

class JsonTest {
  @Test fun escapa() {
    assertEquals("\"a\\\"b\\\\c\\nd\\u0001\"", Json.str("a\"b\\c\nd\u0001"))
  }
  @Test fun valores() {
    assertEquals("null", Json.value(null))
    assertEquals("null", Json.value(Double.NaN))
    assertEquals("true", Json.value(true))
    assertEquals("[1,\"x\"]", Json.value(listOf(1, "x")))
    assertEquals("{\"k\":2.5,\"n\":null}", Json.obj(linkedMapOf("k" to 2.5, "n" to null)))
  }
  @Test fun acentosFicam() {
    assertEquals("\"elétrica\"", Json.str("elétrica"))
  }
}
