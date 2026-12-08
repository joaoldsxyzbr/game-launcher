package br.com.limalabs.jogoteca

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject
import br.com.limalabs.jogoteca.UpdateRules.API_URL
import br.com.limalabs.jogoteca.UpdateRules.REPO
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

private const val ASSET = "Jogoteca.apk"
private const val MIME = "application/vnd.android.package-archive"
private const val MAX_APK = 40L * 1024 * 1024
private const val MAX_JSON = 256L * 1024
private val SHA = Regex("[0-9a-f]{64}")
private fun directory(context: Context) = File(context.cacheDir, "release-update")
private fun authority(context: Context) = context.packageName + ".update-apk"

internal object UpdatePolicy {
    data class Asset(val tag: String, val url: URI, val hash: String, val size: Long)
    fun from(json: JSONObject, currentName: String?): Asset? {
        if (json.optBoolean("draft", true) || json.optBoolean("prerelease", true)) return null
        val tag = json.optString("tag_name")
        if (!UpdateRules.isNewer(tag, currentName)) return null
        val assets = json.optJSONArray("assets") ?: throw UpdateFailure("A versão não inclui um APK verificável.")
        for (i in 0 until assets.length()) {
            val entry = assets.optJSONObject(i) ?: continue
            val expected = "https://github.com/$REPO/releases/download/$tag/$ASSET"
            val rawHash = entry.optString("digest")
            val hash = rawHash.removePrefix("sha256:")
            val size = entry.optLong("size")
            if (entry.optString("name") == ASSET && entry.optString("state") == "uploaded" &&
                entry.optString("browser_download_url") == expected && rawHash.startsWith("sha256:") &&
                SHA.matches(hash) && size in 1L..MAX_APK) {
                return Asset(tag, URI(expected), hash, size)
            }
        }
        throw UpdateFailure("A versão não inclui um APK verificável.")
    }


}

internal class UpdateFailure(message: String) : IOException(message)

internal class UpdateController(private val activity: Activity) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor()
    private var busy = false

    fun check() {
        if ((activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            explain("Canal de teste", "A atualização funciona na versão oficial assinada, não nas prévias.")
            return
        }
        runTask("Consultando versões no GitHub…", ::findRelease) { release ->
            if (release == null) {
                explain("Nenhuma atualização", "Não há uma versão oficial mais nova no GitHub.")
            } else {
                AlertDialog.Builder(activity).setTitle("Jogoteca " + release.tag.removePrefix(UpdateRules.TAG_PREFIX))
                    .setMessage("Baixar a atualização oficial do GitHub? O Android pede confirmação antes de instalar.")
                    .setNegativeButton("Agora não", null)
                    .setPositiveButton("Baixar") { _, _ -> download(release) }.show()
            }
        }
    }

    private fun download(release: UpdatePolicy.Asset) {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(activity).setTitle("Permitir instalação")
                .setMessage("Depois de autorizar a Jogoteca nos ajustes do Android, volte e verifique a atualização de novo.")
                .setNegativeButton("Cancelar", null).setPositiveButton("Abrir ajustes") { _, _ ->
                    launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.packageName)))
                }.show()
            return
        }
        runTask("Baixando e verificando atualização…", { obtain(release) }) { apk ->
            AlertDialog.Builder(activity).setTitle("Atualização verificada")
                .setMessage("Abra o instalador do Android para concluir.")
                .setNegativeButton("Agora não", null)
                .setPositiveButton("Instalar") { _, _ ->
                    val uri = Uri.Builder().scheme("content").authority(authority(activity))
                        .appendPath(apk.name).build()
                    val request = Intent(Intent.ACTION_VIEW).setDataAndType(uri, MIME)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    request.clipData = ClipData.newRawUri(ASSET, uri)
                    launch(request)
                }.show()
        }
    }

    private fun launch(intent: Intent) {
        try {
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            explain("Instalação indisponível", "Este Android não oferece uma tela para concluir a instalação.")
        } catch (_: SecurityException) {
            explain("Instalação bloqueada", "O Android não autorizou abrir o instalador.")
        }
    }

    private fun explain(title: String, message: String) {
        if (!activity.isFinishing && !activity.isDestroyed) {
            AlertDialog.Builder(activity).setTitle(title).setMessage(message).setPositiveButton("OK", null).show()
        }
    }

    private fun <T> runTask(message: String, operation: () -> T, done: (T) -> Unit) {
        if (busy || activity.isFinishing || activity.isDestroyed) return
        busy = true
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        worker.execute {
            val outcome = try { Result.success(operation()) } catch (failure: Exception) { Result.failure(failure) }
            activity.runOnUiThread {
                busy = false
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                outcome.onSuccess(done).onFailure {
                    explain("Não foi possível atualizar", (it as? UpdateFailure)?.message
                        ?: "Confira a internet e tente novamente mais tarde.")
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun installed(): PackageInfo = activity.packageManager.getPackageInfo(
        activity.packageName, PackageManager.GET_SIGNING_CERTIFICATES)

    private fun findRelease(): UpdatePolicy.Asset? = response(URI(API_URL), false) { connection ->
        if (connection.responseCode == 404) return@response null
        if (connection.responseCode != 200) throw UpdateFailure("O GitHub não respondeu à consulta de versões.")
        val json = ByteArrayOutputStream()
        connection.inputStream.use { input -> transfer(input, MAX_JSON) { b, n -> json.write(b, 0, n) } }
        UpdatePolicy.from(JSONObject(json.toString(Charsets.UTF_8.name())), installed().versionName)
    }

    @Suppress("DEPRECATION")
    private fun obtain(release: UpdatePolicy.Asset): File {
        val dir = directory(activity)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cache")
        val temporary = File.createTempFile("download-", ".apk", dir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            response(release.url, true) { connection ->
                if (connection.responseCode != 200) throw UpdateFailure("O GitHub não entregou o APK.")
                if (connection.contentLengthLong >= 0 && connection.contentLengthLong != release.size)
                    throw UpdateFailure("O tamanho do APK não confere.")
                temporary.outputStream().use { out -> connection.inputStream.use { input ->
                    val count = transfer(input, release.size) { b, n ->
                        digest.update(b, 0, n)
                        out.write(b, 0, n)
                    }
                    if (count != release.size) throw UpdateFailure("O download do APK ficou incompleto.")
                } }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (hash != release.hash) throw UpdateFailure("O arquivo recebido não confere com o publicado.")
            val current = installed()
            val candidate = activity.packageManager.getPackageArchiveInfo(temporary.absolutePath,
                PackageManager.GET_SIGNING_CERTIFICATES) ?: throw UpdateFailure("O arquivo recebido não é um APK válido.")
            val signers = current.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
            val otherSigners = candidate.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
            if (candidate.packageName != activity.packageName || candidate.longVersionCode <= current.longVersionCode ||
                candidate.versionName != release.tag.removePrefix(UpdateRules.TAG_PREFIX) ||
                ((candidate.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE) != 0 ||
                signers.isEmpty() || signers != otherSigners) {
                throw UpdateFailure("O APK não é compatível com a versão instalada.")
            }
            val destination = File(dir, hash + ".apk")
            if (!temporary.renameTo(destination)) throw IOException("rename")
            dir.listFiles()?.filter { it != destination }?.forEach { it.delete() }
            return destination
        } finally {
            temporary.delete()
        }
    }

    private fun transfer(input: InputStream, max: Long, consume: (ByteArray, Int) -> Unit): Long {
        val data = ByteArray(32 * 1024)
        var total = 0L
        val deadline = SystemClock.elapsedRealtime() + 90_000L
        while (true) {
            if (Thread.currentThread().isInterrupted || SystemClock.elapsedRealtime() >= deadline) throw IOException("timeout")
            val count = input.read(data)
            if (count < 0) return total
            total += count
            if (total > max) throw UpdateFailure("O arquivo ultrapassou o tamanho permitido.")
            consume(data, count)
        }
    }

    private fun <T> response(initial: URI, downloading: Boolean, read: (HttpsURLConnection) -> T): T {
        var uri = initial
        repeat(4) { hop ->
            if (!UpdateRules.allows(uri, downloading, hop)) throw UpdateFailure("Endereço inesperado na atualização.")
            val connection = uri.toURL().openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("User-Agent", "Jogoteca")
                connection.setRequestProperty("Accept-Encoding", "identity")
                if (!downloading) connection.setRequestProperty("Accept", "application/vnd.github+json")
                if (downloading && connection.responseCode in setOf(301,302,303,307,308)) {
                    uri = uri.resolve(connection.getHeaderField("Location") ?: throw IOException("redirect"))
                } else {
                    return read(connection)
                }
            } finally {
                connection.disconnect()
            }
        }
        throw UpdateFailure("O GitHub enviou redirecionamentos demais.")
    }

    override fun close() { worker.shutdownNow() }
}

/** Private provider: a one-URI read grant is handed to Android's package installer. */
class UpdateApkProvider : ContentProvider() {
    override fun onCreate() = true

    private fun validatedFile(uri: Uri): File {
        val ctx = context ?: throw FileNotFoundException()
        val name = uri.pathSegments.singleOrNull() ?: throw FileNotFoundException()
        if (uri.authority != authority(ctx) || uri.query != null || uri.fragment != null ||
            !name.endsWith(".apk") || !SHA.matches(name.removeSuffix(".apk"))) throw FileNotFoundException()
        val file = File(directory(ctx), name)
        if (!file.isFile) throw FileNotFoundException()
        return file
    }

    override fun getType(uri: Uri): String = MIME

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        return ParcelFileDescriptor.open(validatedFile(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val file = validatedFile(uri)
        val columns = projection?.map { it }?.toTypedArray() ?:
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(columns, 1)
        val row = cursor.newRow()
        for (column in columns) row.add(when (column) {
            OpenableColumns.DISPLAY_NAME -> ASSET
            OpenableColumns.SIZE -> file.length()
            else -> null
        })
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
}
