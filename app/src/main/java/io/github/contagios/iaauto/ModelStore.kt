package io.github.contagios.iaauto

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.security.MessageDigest

data class ModelFile(val file: File, val sha256: String?)

/**
 * Guarda o modelo dentro do armazenamento interno do app.
 * O arquivo é importado de algo que já está no celular (por exemplo, baixado pelo Chrome),
 * então o app não precisa de internet nem de permissão de rede.
 */
class ModelStore(private val context: Context, private val probe: DeviceProbe) {
  private val dir = File(context.filesDir, "models").apply { mkdirs() }

  fun list(): List<ModelFile> =
    dir.listFiles { f -> f.isFile && !f.name.endsWith(".part") && !f.name.endsWith(".sha256") }
      ?.sortedBy { it.name }
      ?.map { ModelFile(it, File(it.path + ".sha256").takeIf { s -> s.exists() }?.readText()?.trim()) }
      ?: emptyList()

  fun delete(m: ModelFile) {
    m.file.delete()
    File(m.file.path + ".sha256").delete()
  }

  /** Copia o arquivo escolhido, calcula o SHA-256 durante a cópia e confere o espaço antes. */
  fun import(uri: Uri, onProgress: (Long, Long) -> Unit): ModelFile {
    val cr = context.contentResolver
    var name = "modelo.litertlm"
    var size = -1L
    cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
      if (c.moveToFirst()) {
        c.getString(0)?.let { name = it }
        if (!c.isNull(1)) size = c.getLong(1)
      }
    }
    require(name.endsWith(".litertlm")) {
      "O arquivo \"$name\" não é .litertlm. Baixe a versão LiteRT-LM do modelo."
    }
    val margin = 300L * 1024 * 1024
    if (size > 0) {
      val free = probe.freeStorageBytes()
      require(free > size + margin) {
        "Espaço insuficiente: precisa de ${(size + margin) / 1048576} MB livres, há ${free / 1048576} MB."
      }
    }
    val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
    val target = File(dir, safe)
    val part = File(dir, "$safe.part")
    val md = MessageDigest.getInstance("SHA-256")
    var copied = 0L
    cr.openInputStream(uri).use { input ->
      requireNotNull(input) { "Não consegui abrir o arquivo escolhido." }
      part.outputStream().use { out ->
        val buf = ByteArray(1 shl 20)
        while (true) {
          val n = input.read(buf)
          if (n < 0) break
          out.write(buf, 0, n)
          md.update(buf, 0, n)
          copied += n
          onProgress(copied, size)
        }
      }
    }
    if (size > 0 && copied != size) {
      part.delete()
      error("Cópia incompleta: $copied de $size bytes.")
    }
    val hex = md.digest().joinToString("") { "%02x".format(it) }
    if (target.exists()) target.delete()
    check(part.renameTo(target)) { "Não consegui finalizar a cópia." }
    File(target.path + ".sha256").writeText(hex)
    return ModelFile(target, hex)
  }
}
