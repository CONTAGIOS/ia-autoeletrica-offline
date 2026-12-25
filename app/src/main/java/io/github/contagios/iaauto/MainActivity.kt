package io.github.contagios.iaauto

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Registro de uma execução, exportado em JSON para análise. */
data class RunRecord(
  val time: String,
  val label: String,
  val prompt: String,
  val withImage: Boolean,
  val config: LabConfig,
  val model: String?,
  val answer: String,
  val stats: RunStats,
)

class MainActivity : ComponentActivity() {
  private lateinit var probe: DeviceProbe
  private lateinit var store: ModelStore
  private val lab = LlmLab()

  // Estado da tela
  private var status by mutableStateOf("Pronto.")
  private var busy by mutableStateOf(false)
  private var progress by mutableStateOf<Float?>(null)
  private var models by mutableStateOf<List<ModelFile>>(emptyList())
  private var selected by mutableStateOf<ModelFile?>(null)
  private var cfg by mutableStateOf(LabConfig())
  private var prompt by mutableStateOf(Bench.ITEMS[0].prompt)
  private var imageTga by mutableStateOf<ByteArray?>(null)
  private var imageInfo by mutableStateOf<String?>(null)
  private var answer by mutableStateOf("")
  private var live by mutableStateOf("")
  private var pendingLoadMs: Long? = null
  private val records = mutableStateListOf<RunRecord>()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    probe = DeviceProbe(this)
    store = ModelStore(this, probe)
    refreshModels()
    setContent {
      MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(Modifier.fillMaxSize()) { Screen() }
      }
    }
  }

  override fun onDestroy() {
    lifecycleScope.launch { lab.unload() }
    super.onDestroy()
  }

  private fun refreshModels() {
    models = store.list()
    if (selected == null || models.none { it.file == selected?.file }) selected = models.firstOrNull()
  }

  // ---------- ações ----------

  private fun importModel(uri: Uri) {
    busy = true
    status = "Copiando o modelo para o app…"
    lifecycleScope.launch {
      try {
        val m = withContext(Dispatchers.IO) {
          store.import(uri) { done, total ->
            if (total > 0) progress = done.toFloat() / total
          }
        }
        refreshModels()
        selected = models.firstOrNull { it.file == m.file }
        status = "Modelo importado: ${m.file.name}\nSHA-256: ${m.sha256}"
      } catch (t: Throwable) {
        status = "Falha ao importar: ${t.message}"
      } finally {
        busy = false
        progress = null
      }
    }
  }

  private fun loadModel() {
    val m = selected ?: run { status = "Importe um modelo primeiro."; return }
    busy = true
    status = "Carregando ${m.file.name} (${cfg.backend}${if (cfg.vision) ", imagem ${cfg.visionBackend}" else ""})…"
    lifecycleScope.launch {
      try {
        val ms = lab.load(m.file, cfg)
        pendingLoadMs = ms
        status = "Modelo carregado em ${ms / 1000.0} s. Memória do app: ${probe.appPssMb()} MB."
      } catch (t: Throwable) {
        val msg = "${t.javaClass.simpleName}: ${t.message}"
        status = "Falha ao carregar: $msg"
        records.add(0, RunRecord(now(), "falha-ao-carregar", "", false, cfg, m.file.name, "",
          emptyStats(error = msg)))
        saveRecord(records.first())
      } finally {
        busy = false
      }
    }
  }

  private fun unloadModel() {
    lifecycleScope.launch {
      lab.unload()
      status = "Modelo descarregado. Memória do app: ${probe.appPssMb()} MB."
    }
  }

  private fun pickImage(uri: Uri) {
    lifecycleScope.launch {
      try {
        val (tga, info) = withContext(Dispatchers.IO) { loadImage(uri) }
        imageTga = tga
        imageInfo = info
      } catch (t: Throwable) {
        status = "Não consegui ler a foto: ${t.message}"
      }
    }
  }

  private fun loadImage(uri: Uri): Pair<ByteArray, String> {
    val src = ImageDecoder.createSource(contentResolver, uri)
    val bmp = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
      val (w, h) = Tga.fitSize(info.size.width, info.size.height, 768)
      decoder.setTargetSize(w, h)
      decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    val soft = if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
    val px = IntArray(soft.width * soft.height)
    soft.getPixels(px, 0, soft.width, 0, 0, soft.width, soft.height)
    return Tga.encode(soft.width, soft.height, px) to "${soft.width}x${soft.height} px"
  }

  /** Executa uma pergunta medindo tempo, memória, temperatura e bateria. */
  private suspend fun runOne(label: String, text: String, img: ByteArray?): RunRecord {
    val (batStart, _) = probe.battery()
    var peakPss = probe.appPssMb()
    var minAvail = probe.systemAvailMb()
    var maxThermal = probe.thermalStatus()
    var maxHead = probe.thermalHeadroom()
    var first: Long? = null
    var chunks = 0
    live = ""
    val sampler = lifecycleScope.launch(Dispatchers.Default) {
      var tick = 0
      while (isActive) {
        delay(1000)
        peakPss = maxOf(peakPss, probe.appPssMb())
        minAvail = minOf(minAvail, probe.systemAvailMb())
        maxThermal = maxOf(maxThermal, probe.thermalStatus())
        if (tick++ % 3 == 0) probe.thermalHeadroom()?.let { h -> maxHead = maxOf(maxHead ?: h, h) }
      }
    }
    val t0 = System.nanoTime()
    var err: String? = null
    var out = ""
    try {
      out = lab.ask(text, img) { piece, ms ->
        if (first == null) first = ms
        chunks++
        lifecycleScope.launch { live += piece }
      }
    } catch (c: CancellationException) {
      throw c
    } catch (t: Throwable) {
      err = "${t.javaClass.simpleName}: ${t.message}"
    } finally {
      sampler.cancel()
    }
    val total = (System.nanoTime() - t0) / 1_000_000
    val (batEnd, batTemp) = probe.battery()
    val stats = RunStats(
      loadMs = pendingLoadMs, firstChunkMs = first, totalMs = total, chunks = chunks, chars = out.length,
      peakPssMb = peakPss, minAvailMb = minAvail, maxThermalStatus = maxThermal, maxHeadroom = maxHead,
      batteryStartPct = batStart, batteryEndPct = batEnd, batteryTempC = batTemp, error = err,
    )
    pendingLoadMs = null
    val rec = RunRecord(now(), label, text, img != null, lab.loaded ?: cfg, lab.loadedFile, out, stats)
    records.add(0, rec)
    saveRecord(rec)
    return rec
  }

  private fun runFree() {
    if (!lab.isLoaded) { status = "Carregue o modelo primeiro."; return }
    busy = true
    status = "Gerando resposta…"
    lifecycleScope.launch {
      try {
        val r = runOne("livre", prompt, imageTga)
        answer = r.answer
        status = summary(r.stats)
      } finally {
        busy = false
      }
    }
  }

  private fun runBench() {
    if (!lab.isLoaded) { status = "Carregue o modelo primeiro."; return }
    busy = true
    lifecycleScope.launch {
      try {
        Bench.ITEMS.forEachIndexed { i, item ->
          status = "Bateria de testes: ${i + 1} de ${Bench.ITEMS.size} (${item.id})…"
          progress = i.toFloat() / Bench.ITEMS.size
          val r = runOne(item.id, item.prompt, null)
          answer = r.answer
        }
        status = "Bateria concluída. Exporte os resultados e me envie o arquivo."
      } finally {
        busy = false
        progress = null
      }
    }
  }

  // ---------- registro e exportação ----------

  private val resultsFile get() = File(filesDir, "resultados.jsonl")

  private fun saveRecord(r: RunRecord) {
    runCatching { resultsFile.appendText(recordJson(r) + "\n") }
  }

  private fun recordJson(r: RunRecord): String = Json.obj(
    mapOf(
      "hora" to r.time, "teste" to r.label, "pergunta" to r.prompt, "com_imagem" to r.withImage,
      "modelo" to r.model,
      "config" to mapOf(
        "backend" to r.config.backend, "imagem" to r.config.vision, "backend_imagem" to r.config.visionBackend,
        "max_tokens" to r.config.maxTokens, "temperatura" to r.config.temperature,
        "top_k" to r.config.topK, "top_p" to r.config.topP,
      ),
      "medidas" to mapOf(
        "carregamento_ms" to r.stats.loadMs, "primeiro_pedaco_ms" to r.stats.firstChunkMs,
        "total_ms" to r.stats.totalMs, "pedacos" to r.stats.chunks, "caracteres" to r.stats.chars,
        "pedacos_por_s" to r.stats.chunksPerSecond(), "pico_memoria_app_mb" to r.stats.peakPssMb,
        "menor_memoria_livre_mb" to r.stats.minAvailMb,
        "temperatura_status" to DeviceProbe.thermalName(r.stats.maxThermalStatus),
        "headroom_termico_max" to r.stats.maxHeadroom,
        "bateria_inicio_pct" to r.stats.batteryStartPct, "bateria_fim_pct" to r.stats.batteryEndPct,
        "bateria_temp_c" to r.stats.batteryTempC, "erro" to r.stats.error,
      ),
      "resposta" to r.answer,
    )
  )

  private fun exportTo(uri: Uri) {
    lifecycleScope.launch {
      try {
        withContext(Dispatchers.IO) {
          val lines = if (resultsFile.exists()) resultsFile.readLines().filter { it.isNotBlank() } else emptyList()
          val body = "{\"app\":\"ia-autoeletrica-lab 0.1.0\",\"aparelho\":" + Json.value(probe.info()) +
            ",\"execucoes\":[" + lines.joinToString(",") + "]}"
          contentResolver.openOutputStream(uri)?.use { it.write(body.toByteArray()) }
            ?: error("não consegui abrir o destino")
        }
        status = "Resultados exportados."
      } catch (t: Throwable) {
        status = "Falha ao exportar: ${t.message}"
      }
    }
  }

  private fun now() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

  private fun emptyStats(error: String) = RunStats(null, null, 0, 0, 0, probe.appPssMb(), probe.systemAvailMb(),
    probe.thermalStatus(), probe.thermalHeadroom(), null, null, null, error)

  private fun summary(s: RunStats): String = buildString {
    if (s.error != null) append("ERRO: ${s.error}\n")
    s.loadMs?.let { append("Carregamento: ${it / 1000.0} s · ") }
    append("1º texto: ${s.firstChunkMs?.let { "${it / 1000.0} s" } ?: "—"} · total: ${s.totalMs / 1000.0} s\n")
    append("Velocidade: ${s.chunksPerSecond()?.let { "%.1f".format(it) } ?: "—"} pedaços/s · ${s.chars} caracteres\n")
    append("Memória do app (pico): ${s.peakPssMb} MB · livre no sistema (mín.): ${s.minAvailMb} MB\n")
    append("Temperatura: ${DeviceProbe.thermalName(s.maxThermalStatus)} · bateria ${s.batteryStartPct}%→${s.batteryEndPct}% (${s.batteryTempC} °C)")
  }

  // ---------- tela ----------

  @Composable
  private fun Screen() {
    val scope = rememberCoroutineScope()
    val pickModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::importModel) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::pickImage) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(::exportTo) }

    Column(
      Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("IA Autoelétrica · Laboratório", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
      Text("Etapa 1: medir se a IA roda neste celular. Tudo offline.", style = MaterialTheme.typography.bodyMedium)

      Section("Aparelho") {
        val i = probe.info()
        Text("${i["fabricante"]} ${i["modelo"]} · ${i["soc_fabricante"]} ${i["soc_modelo"]}")
        Text("Android ${i["android"]} · RAM ${i["ram_total_mb"]} MB (livre ${i["ram_livre_mb"]} MB) · espaço livre ${i["armazenamento_livre_mb"]} MB")
      }

      Section("Modelo") {
        if (models.isEmpty()) Text("Nenhum modelo importado. Baixe o arquivo .litertlm pelo Chrome e importe aqui.")
        models.forEach { m ->
          Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = selected?.file == m.file, onClick = { selected = m },
              label = { Text("${m.file.name} · ${m.file.length() / 1048576} MB") })
          }
        }
        selected?.sha256?.let { Text("SHA-256: $it", style = MaterialTheme.typography.bodySmall) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(enabled = !busy, onClick = { pickModel.launch(arrayOf("*/*")) }) { Text("Importar arquivo") }
          selected?.let { m ->
            OutlinedButton(enabled = !busy && !lab.isLoaded, onClick = { store.delete(m); refreshModels() }) { Text("Apagar") }
          }
        }
      }

      Section("Configuração") {
        Text("Processamento")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf("CPU", "GPU").forEach { b ->
            FilterChip(selected = cfg.backend == b, onClick = { cfg = cfg.copy(backend = b) }, label = { Text(b) })
          }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Switch(checked = cfg.vision, onCheckedChange = { cfg = cfg.copy(vision = it) })
          Spacer(Modifier.padding(4.dp))
          Text("Carregar leitura de imagem (usa mais memória)")
        }
        if (cfg.vision) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf("CPU", "GPU").forEach { b ->
            FilterChip(selected = cfg.visionBackend == b, onClick = { cfg = cfg.copy(visionBackend = b) }, label = { Text("Imagem $b") })
          }
        }
        Text("Contexto máximo (tokens)")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(1024, 2048, 4096).forEach { n ->
            FilterChip(selected = cfg.maxTokens == n, onClick = { cfg = cfg.copy(maxTokens = n) }, label = { Text("$n") })
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(enabled = !busy && selected != null, onClick = ::loadModel) { Text(if (lab.isLoaded) "Recarregar" else "Carregar modelo") }
          OutlinedButton(enabled = !busy && lab.isLoaded, onClick = ::unloadModel) { Text("Descarregar") }
        }
        Text("Mudou a configuração? Toque em Recarregar para valer.", style = MaterialTheme.typography.bodySmall)
      }

      Section("Teste livre") {
        OutlinedTextField(value = prompt, onValueChange = { prompt = it }, modifier = Modifier.fillMaxWidth(),
          label = { Text("Pergunta") }, minLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          OutlinedButton(enabled = !busy, onClick = {
            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
          }) { Text(if (imageTga == null) "Anexar foto" else "Trocar foto") }
          imageInfo?.let { Text("Foto: $it") }
          if (imageTga != null) OutlinedButton(onClick = { imageTga = null; imageInfo = null }) { Text("Tirar") }
        }
        Button(enabled = !busy && lab.isLoaded, onClick = ::runFree, modifier = Modifier.fillMaxWidth()) { Text("Enviar") }
      }

      Section("Bateria de testes (5 perguntas fixas)") {
        Text("Mede velocidade, memória e calor, e grava as respostas para conferirmos com a apostila.")
        Button(enabled = !busy && lab.isLoaded, onClick = ::runBench, modifier = Modifier.fillMaxWidth()) { Text("Rodar bateria") }
      }

      Section("Situação") {
        progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        Text(status)
        if (live.isNotEmpty() && busy) {
          Spacer(Modifier.height(4.dp))
          Text(live, style = MaterialTheme.typography.bodyMedium)
        } else if (answer.isNotEmpty()) {
          Spacer(Modifier.height(4.dp))
          Text("Resposta:", fontWeight = FontWeight.Bold)
          Text(answer)
        }
      }

      Section("Resultados (${records.size} nesta sessão)") {
        Button(onClick = { export.launch("resultados-ia-${System.currentTimeMillis()}.json") }) { Text("Exportar resultados") }
        records.take(10).forEach { r ->
          Text("${r.time} · ${r.label} · ${r.config.backend}${if (r.withImage) " · foto" else ""}", fontWeight = FontWeight.Bold)
          Text(summary(r.stats), style = MaterialTheme.typography.bodySmall)
        }
      }
      Spacer(Modifier.height(24.dp))
    }
  }

  @Composable
  private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        content()
      }
    }
  }
}
