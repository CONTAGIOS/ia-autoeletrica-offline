package io.github.contagios.iaauto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchTest {
  @Test fun cincoItensUnicos() {
    assertEquals(5, Bench.ITEMS.size)
    assertEquals(5, Bench.ITEMS.map { it.id }.toSet().size)
    Bench.ITEMS.forEach { assertTrue(it.prompt.isNotBlank() && it.whatToCheck.isNotBlank()) }
  }
  @Test fun regrasDeSegurancaPresentes() {
    assertTrue(Bench.SYSTEM.contains("fusível", ignoreCase = true))
  }
}
