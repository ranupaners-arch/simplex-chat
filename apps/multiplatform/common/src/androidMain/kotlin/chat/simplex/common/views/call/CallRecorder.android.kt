package chat.simplex.common.views.call

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import chat.simplex.common.platform.*
import chat.simplex.common.views.helpers.AlertManager
import chat.simplex.common.views.helpers.generalGetString
import chat.simplex.res.MR
import kotlinx.coroutines.*
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

/**
 * bubuLand: rekam panggilan ke galeri.
 * Rekaman dibuat oleh `www/android/recorder.js` di WebView panggilan, potongannya dikirim lewat
 * antarmuka JS `BubuRecorder` dan ditulis ke file sementara, lalu disalin ke MediaStore saat selesai.
 */
object CallRecorder {
  val recording = mutableStateOf(false)
  val startedAt = mutableStateOf<Long?>(null)

  private var tmpFile: File? = null
  private var out: FileOutputStream? = null
  private var video = false
  private var contactName = ""
  private var finished: CompletableDeferred<Unit>? = null

  // WebView methods must be called on Main thread
  fun start(wv: WebView?, isVideo: Boolean, name: String) {
    if (wv == null || recording.value) return
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
      ContextCompat.checkSelfPermission(androidAppContext, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
    ) {
      AlertManager.shared.showAlertMsg(
        generalGetString(MR.strings.call_recording_storage_permission_title),
        generalGetString(MR.strings.call_recording_storage_permission_desc)
      )
      return
    }
    try {
      val f = File.createTempFile("call-recording", ".tmp", androidAppContext.cacheDir)
      tmpFile = f
      out = FileOutputStream(f)
    } catch (e: Exception) {
      Log.e(TAG, "CallRecorder.start: ${e.stackTraceToString()}")
      showToast(generalGetString(MR.strings.call_recording_failed).format(e.message ?: ""))
      return
    }
    video = isVideo
    contactName = name
    finished = CompletableDeferred()
    recording.value = true
    startedAt.value = System.currentTimeMillis()
    wv.evaluateJavascript("bubuRecorder.start($isVideo)", null)
  }

  fun stop(wv: WebView?) {
    if (!recording.value) return
    wv?.evaluateJavascript("bubuRecorder.stop()", null)
  }

  /** Dipanggil sebelum WebView panggilan dihancurkan, supaya potongan terakhir sempat tersimpan. */
  suspend fun finishBeforeDestroy(wv: WebView?) {
    val f = finished ?: return
    if (!recording.value) return
    stop(wv)
    withTimeoutOrNull(5_000) { f.await() }
  }

  private fun cleanup() {
    runCatching { out?.close() }
    out = null
    tmpFile?.delete()
    tmpFile = null
    finished?.complete(Unit)
    finished = null
    CoroutineScope(Dispatchers.Main).launch {
      recording.value = false
      startedAt.value = null
    }
  }

  private fun onChunk(b64: String) {
    val o = out ?: return
    try {
      o.write(Base64.decode(b64, Base64.DEFAULT))
    } catch (e: Exception) {
      onError("write: ${e.message}")
    }
  }

  private fun onDone(mimeType: String) {
    val f = tmpFile ?: return cleanup()
    runCatching { out?.close() }
    out = null
    val saved = try {
      saveToGallery(f, mimeType)
    } catch (e: Exception) {
      Log.e(TAG, "CallRecorder.save: ${e.stackTraceToString()}")
      false
    }
    cleanup()
    CoroutineScope(Dispatchers.Main).launch {
      showToast(if (saved) generalGetString(MR.strings.call_recording_saved) else generalGetString(MR.strings.call_recording_failed).format(""))
    }
  }

  private fun onError(message: String) {
    Log.e(TAG, "CallRecorder: $message")
    cleanup()
    CoroutineScope(Dispatchers.Main).launch {
      showToast(generalGetString(MR.strings.call_recording_failed).format(message))
    }
  }

  private fun saveToGallery(src: File, mimeType: String): Boolean {
    if (src.length() == 0L) return false
    val mime = mimeType.substringBefore(";").ifEmpty { if (video) "video/mp4" else "audio/mp4" }
    val ext = when {
      mime.endsWith("webm") -> "webm"
      video -> "mp4"
      else -> "m4a"
    }
    val time = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    val safeName = contactName.replace(Regex("[^\\p{L}\\p{N}._-]+"), "_").take(40).ifEmpty { "panggilan" }
    val fileName = "bubuLand-$safeName-$time.$ext"
    val dirType = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val resolver = androidAppContext.contentResolver
      val collection = if (video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
      else MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
      val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "$dirType/bubuLand")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
      }
      val uri = resolver.insert(collection, values) ?: return false
      val written = resolver.openOutputStream(uri)?.use { o -> src.inputStream().use { it.copyTo(o) } }
      if (written == null) {
        resolver.delete(uri, null, null)
        return false
      }
      values.clear()
      values.put(MediaStore.MediaColumns.IS_PENDING, 0)
      resolver.update(uri, values, null, null)
    } else {
      @Suppress("DEPRECATION")
      val dir = File(Environment.getExternalStoragePublicDirectory(dirType), "bubuLand")
      dir.mkdirs()
      val dst = File(dir, fileName)
      src.copyTo(dst, overwrite = true)
      MediaScannerConnection.scanFile(androidAppContext, arrayOf(dst.absolutePath), arrayOf(mime), null)
    }
    return true
  }

  /** Antarmuka JS `BubuRecorder`, dipanggil dari thread JavaBridge secara berurutan. */
  object JsInterface {
    @JavascriptInterface fun chunk(b64: String) = onChunk(b64)
    @JavascriptInterface fun done(mimeType: String) = onDone(mimeType)
    @JavascriptInterface fun error(message: String) = onError(message)
  }
}
