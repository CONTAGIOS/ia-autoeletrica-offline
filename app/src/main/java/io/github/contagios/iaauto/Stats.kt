package io.github.contagios.iaauto

/** Resultado medido de uma execução. Tudo que está aqui foi medido no aparelho, nada estimado. */
data class RunStats(
  val loadMs: Long?,           // tempo de carregar o modelo (só na primeira execução após carregar)
  val firstChunkMs: Long?,     // do envio até o primeiro pedaço de texto
  val totalMs: Long,           // do envio até o fim
  val chunks: Int,             // pedaços recebidos do LiteRT-LM (aproxima tokens, não é contagem exata)
  val chars: Int,
  val peakPssMb: Int?,         // pico de memória do app (PSS) durante a resposta
  val minAvailMb: Int?,        // menor memória livre do sistema durante a resposta
  val maxThermalStatus: Int?,  // PowerManager.THERMAL_STATUS_* (0 = nenhum)
  val maxHeadroom: Float?,     // getThermalHeadroom: 1.0 = limite severo
  val batteryStartPct: Int?,
  val batteryEndPct: Int?,
  val batteryTempC: Float?,
  val error: String?,
) {
  /** Pedaços por segundo depois do primeiro pedaço. */
  fun chunksPerSecond(): Double? {
    val first = firstChunkMs ?: return null
    val genMs = totalMs - first
    if (chunks < 2 || genMs <= 0) return null
    return (chunks - 1) * 1000.0 / genMs
  }
}
