package io.github.contagios.iaauto

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

data class LabConfig(
  val backend: String = "CPU",        // "CPU" ou "GPU"
  val vision: Boolean = false,        // carregar o codificador de imagem (gasta mais memória)
  val visionBackend: String = "CPU",
  val maxTokens: Int = 2048,          // janela de contexto pequena para caber em 6 GB
  val temperature: Double = 0.4,
  val topK: Int = 40,
  val topP: Double = 0.95,
)

/**
 * Carrega o modelo com LiteRT-LM e executa perguntas.
 * Toda chamada ao motor roda numa única thread dedicada, fora da tela.
 * Cada pergunta usa uma conversa nova: o estado do caso fica no app, não na memória do modelo.
 */
class LlmLab {
  private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "llm").apply { isDaemon = true } }
  private val dispatcher = thread.asCoroutineDispatcher()
  private var engine: Engine? = null
  var loaded: LabConfig? = null
    private set
  var loadedFile: String? = null
    private set

  val isLoaded get() = engine != null

  private fun backendOf(name: String): Backend = if (name == "GPU") Backend.GPU() else Backend.CPU()

  /** Devolve o tempo de carregamento em milissegundos. Lança exceção se falhar (por exemplo, GPU incompatível). */
  suspend fun load(model: File, cfg: LabConfig): Long = withContext(dispatcher) {
    unloadNow()
    val config = EngineConfig(
      modelPath = model.absolutePath,
      backend = backendOf(cfg.backend),
      visionBackend = if (cfg.vision) backendOf(cfg.visionBackend) else null,
      audioBackend = null,
      maxNumTokens = cfg.maxTokens,
    )
    val t0 = System.nanoTime()
    val e = Engine(config)
    try {
      e.initialize()
    } catch (t: Throwable) {
      runCatching { e.close() }
      throw t
    }
    engine = e
    loaded = cfg
    loadedFile = model.name
    (System.nanoTime() - t0) / 1_000_000
  }

  suspend fun unload() = withContext(dispatcher) { unloadNow() }

  private fun unloadNow() {
    runCatching { engine?.close() }
    engine = null
    loaded = null
    loadedFile = null
  }

  /**
   * Envia uma pergunta (com imagem opcional, já em TGA) e devolve o texto completo.
   * [onChunk] recebe cada pedaço assim que chega, com o tempo desde o envio.
   */
  suspend fun ask(
    prompt: String,
    imageTga: ByteArray?,
    onChunk: (String, Long) -> Unit,
  ): String = withContext(dispatcher) {
    val e = checkNotNull(engine) { "Modelo não carregado." }
    val cfg = checkNotNull(loaded)
    if (imageTga != null) check(cfg.vision) { "Carregue o modelo com a opção de imagem ligada." }
    val conversation = e.createConversation(
      ConversationConfig(
        samplerConfig = SamplerConfig(topK = cfg.topK, topP = cfg.topP, temperature = cfg.temperature),
        systemInstruction = Contents.of(Bench.SYSTEM),
      )
    )
    try {
      val parts = mutableListOf<Content>()
      if (imageTga != null) parts.add(Content.ImageBytes(imageTga))
      parts.add(Content.Text(prompt))   // texto depois da imagem, como no AI Edge Gallery
      val t0 = System.nanoTime()
      val sb = StringBuilder()
      suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { runCatching { conversation.cancelProcess() } }
        conversation.sendMessageAsync(
          Contents.of(parts),
          object : MessageCallback {
            override fun onMessage(message: Message) {
              val piece = message.toString()
              sb.append(piece)
              onChunk(piece, (System.nanoTime() - t0) / 1_000_000)
            }
            override fun onDone() {
              if (cont.isActive) cont.resume(Unit)
            }
            override fun onError(throwable: Throwable) {
              if (cont.isActive) cont.resumeWith(Result.failure(throwable))
            }
          },
        )
      }
      sb.toString()
    } finally {
      runCatching { conversation.close() }
    }
  }
}
