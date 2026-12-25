package io.github.contagios.iaauto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatsTest {
  private fun s(first: Long?, total: Long, chunks: Int) =
    RunStats(null, first, total, chunks, 0, null, null, null, null, null, null, null, null)

  @Test fun velocidade() {
    assertEquals(10.0, s(1000, 3000, 21).chunksPerSecond()!!, 1e-9)
  }
  @Test fun semDadosSuficientes() {
    assertNull(s(null, 3000, 10).chunksPerSecond())
    assertNull(s(1000, 3000, 1).chunksPerSecond())
    assertNull(s(3000, 3000, 5).chunksPerSecond())
  }
}
