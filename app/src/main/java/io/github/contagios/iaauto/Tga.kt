package io.github.contagios.iaauto

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Converte pixels ARGB (como Bitmap.getPixels entrega) em TGA 32 bits sem compressão,
 * de cima para baixo. É o mesmo formato que o Google AI Edge Gallery entrega ao
 * LiteRT-LM em Content.ImageBytes (Apache 2.0). Código próprio, sem dependência do Android,
 * para poder ser testado no computador.
 */
object Tga {
  const val HEADER = 20

  fun encode(width: Int, height: Int, argb: IntArray): ByteArray {
    require(width in 1..65535 && height in 1..65535) { "tamanho inválido: ${width}x$height" }
    require(argb.size == width * height) { "esperava ${width * height} pixels, veio ${argb.size}" }
    val data = ByteArray(HEADER + width * height * 4)
    data[0] = 2                      // 2 bytes de identificação (alinhamento)
    data[2] = 2                      // cor verdadeira, sem compressão
    data[12] = (width and 0xFF).toByte()
    data[13] = ((width shr 8) and 0xFF).toByte()
    data[14] = (height and 0xFF).toByte()
    data[15] = ((height shr 8) and 0xFF).toByte()
    data[16] = 32                    // 32 bits por pixel
    data[17] = 0x28                  // de cima para baixo, 8 bits de alfa
    val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    buf.position(HEADER)
    buf.asIntBuffer().put(argb)      // ARGB em little-endian = bytes B, G, R, A
    return data
  }

  /** Lado maior limitado a [maxSide], mantendo a proporção. */
  fun fitSize(width: Int, height: Int, maxSide: Int): Pair<Int, Int> {
    require(width > 0 && height > 0 && maxSide > 0)
    val big = maxOf(width, height)
    if (big <= maxSide) return width to height
    val scale = maxSide.toDouble() / big
    return maxOf(1, Math.round(width * scale).toInt()) to maxOf(1, Math.round(height * scale).toInt())
  }
}
