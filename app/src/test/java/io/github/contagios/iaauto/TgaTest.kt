package io.github.contagios.iaauto

import org.junit.Assert.assertEquals
import org.junit.Test

class TgaTest {
  @Test fun cabecalhoEPixels() {
    val px = intArrayOf(0xFF112233.toInt(), 0x80445566.toInt())
    val d = Tga.encode(2, 1, px)
    assertEquals(Tga.HEADER + 8, d.size)
    assertEquals(2, d[2].toInt())               // imagem truecolor sem compressão
    assertEquals(2, d[12].toInt()); assertEquals(0, d[13].toInt())   // largura 2
    assertEquals(1, d[14].toInt()); assertEquals(0, d[15].toInt())   // altura 1
    assertEquals(32, d[16].toInt())             // 32 bits por pixel
    assertEquals(0x28, d[17].toInt())           // origem no topo + 8 bits alfa
    // ARGB 0xFF112233 em little-endian = B G R A
    assertEquals(0x33, d[20].toInt() and 0xFF)
    assertEquals(0x22, d[21].toInt() and 0xFF)
    assertEquals(0x11, d[22].toInt() and 0xFF)
    assertEquals(0xFF, d[23].toInt() and 0xFF)
    assertEquals(0x80, d[27].toInt() and 0xFF)
  }

  @Test(expected = IllegalArgumentException::class)
  fun tamanhoErradoFalha() { Tga.encode(2, 2, IntArray(3)) }

  @Test fun reduzMantendoProporcao() {
    assertEquals(768 to 576, Tga.fitSize(4000, 3000, 768))
    assertEquals(576 to 768, Tga.fitSize(3000, 4000, 768))
    assertEquals(500 to 300, Tga.fitSize(500, 300, 768))   // não aumenta
  }
}
