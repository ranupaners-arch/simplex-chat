package chat.simplex.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import chat.simplex.app.model.NtfManager
import chat.simplex.common.model.ChatController
import chat.simplex.common.model.NotificationsMode
import chat.simplex.common.platform.Log
import chat.simplex.common.platform.TAG
import chat.simplex.common.views.helpers.AlertManager
import chat.simplex.common.views.helpers.DBMigrationResult
import chat.simplex.common.views.helpers.generalGetString
import chat.simplex.common.views.helpers.withLongRunningApi
import chat.simplex.res.*
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * bubuLand: notifikasi lewat Firebase Cloud Messaging (mode notifikasi PUSH).
 * Push dari server notifikasi pribadi hanya membangunkan app; pesan diambil dari server SMP sendiri,
 * jadi isi pesan tidak pernah lewat Google.
 */
object FcmPush {
  private const val PREFS = "bubuland_fcm"
  private const val PREF_TOKEN = "token"
  private const val PREF_BATTERY_ASKED = "battery_asked"

  private val configured: Boolean
    get() = BuildConfig.FCM_APP_ID.isNotEmpty() && BuildConfig.FCM_PROJECT_ID.isNotEmpty()

  fun available(context: Context): Boolean =
    configured && GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS

  /** Dipanggil di SimplexApp.onCreate. Firebase diinisialisasi manual tanpa google-services.json di APK. */
  fun init(context: Context) {
    if (!configured || FirebaseApp.getApps(context).isNotEmpty()) return
    try {
      val options = FirebaseOptions.Builder()
        .setApplicationId(BuildConfig.FCM_APP_ID)
        .setApiKey(BuildConfig.FCM_API_KEY)
        .setProjectId(BuildConfig.FCM_PROJECT_ID)
        .setGcmSenderId(BuildConfig.FCM_SENDER_ID)
        .build()
      FirebaseApp.initializeApp(context, options)
    } catch (e: Exception) {
      Log.e(TAG, "FcmPush.init: ${e.stackTraceToString()}")
    }
  }

  private fun prefs() = SimplexApp.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

  private var savedToken: String?
    get() = prefs().getString(PREF_TOKEN, null)
    set(value) {
      prefs().edit().apply { if (value == null) remove(PREF_TOKEN) else putString(PREF_TOKEN, value) }.apply()
    }

  /** Mode PUSH dipilih, atau chat dimulai dalam mode PUSH: ambil token dan daftarkan ke server notifikasi. */
  fun enable() {
    if (!available(SimplexApp.context)) return
    try {
      val fm = FirebaseMessaging.getInstance()
      fm.isAutoInitEnabled = true
      fm.token
        .addOnSuccessListener { token -> register(token) }
        .addOnFailureListener { e -> Log.e(TAG, "FcmPush: failed getting token: ${e.message}") }
    } catch (e: Exception) {
      Log.e(TAG, "FcmPush.enable: ${e.stackTraceToString()}")
    }
  }

  fun register(token: String) {
    // disimpan dulu: push verifikasi bisa datang sebelum perintah register selesai
    savedToken = token
    withLongRunningApi {
      try {
        if (!ChatController.apiRegisterFcmToken(token)) Log.e(TAG, "FcmPush: token registration failed")
      } catch (e: Exception) {
        Log.e(TAG, "FcmPush.register: ${e.message}")
      }
    }
  }

  fun verify(nonce: String, code: String) {
    val token = savedToken ?: return
    withLongRunningApi {
      try {
        if (!ChatController.apiVerifyFcmToken(token, nonce, code)) Log.e(TAG, "FcmPush: token verification failed")
      } catch (e: Exception) {
        Log.e(TAG, "FcmPush.verify: ${e.message}")
      }
    }
  }

  /**
   * App yang sering dimatikan HP harus bangun dari nol saat push datang (lebih lambat).
   * Minta sekali agar bubuLand tidak dibatasi baterai; [force] = dari tombol di pengaturan.
   */
  fun askBatteryIfNeeded(force: Boolean = false) {
    if (SimplexService.isBackgroundAllowed()) return
    if (!force && prefs().getBoolean(PREF_BATTERY_ASKED, false)) return
    prefs().edit().putBoolean(PREF_BATTERY_ASKED, true).apply()
    AlertManager.shared.showAlertDialog(
      title = generalGetString(MR.strings.push_battery_title),
      text = generalGetString(MR.strings.push_battery_desc),
      confirmText = generalGetString(MR.strings.push_battery_allow),
      onConfirm = {
        if (!SimplexService.isIgnoringBatteryOptimizations()) SimplexService.askAboutIgnoringBatteryOptimization()
        else SimplexService.askToUnrestrictBackground()
      }
    )
  }

  /** Mode lain dipilih: hapus token dari server notifikasi dan dari Firebase. */
  fun disable() {
    val token = savedToken ?: return
    savedToken = null
    withLongRunningApi {
      try {
        ChatController.apiDeleteFcmToken(token)
      } catch (e: Exception) {
        Log.e(TAG, "FcmPush.disable: ${e.message}")
      }
    }
    try {
      FirebaseMessaging.getInstance().isAutoInitEnabled = false
      FirebaseMessaging.getInstance().deleteToken()
    } catch (e: Exception) {
      Log.e(TAG, "FcmPush.disable: ${e.message}")
    }
  }
}

class FcmService : FirebaseMessagingService() {
  override fun onNewToken(token: String) {
    if (ChatController.appPrefs.notificationsMode.get() == NotificationsMode.PUSH) FcmPush.register(token)
  }

  override fun onMessageReceived(message: RemoteMessage) {
    val data = message.data
    Log.d(TAG, "FcmService: push ${data["type"]}")
    if (data["type"] == "verification") {
      val nonce = data["nonce"]
      val code = data["verification"]
      if (nonce != null && code != null) FcmPush.verify(nonce, code)
    } else {
      // bubuLand: tampilkan "Pesan baru" langsung, diganti isi asli setelah pesan diambil
      if (data["type"] == "message") NtfManager.showPushPlaceholder()
      // proses app sudah dimulai (SimplexApp.onCreate memulai chat); worker menjaganya tetap hidup sampai pesan diterima
      PushFetchWorker.start(this)
    }
  }
}

object PushFetchWorker {
  private const val UNIQUE_WORK_TAG = BuildConfig.APPLICATION_ID + ".PUSH_MESSAGES_FETCHER"

  fun start(context: Context) {
    val request = OneTimeWorkRequest.Builder(PushFetchWork::class.java)
      .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
      .build()
    WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_WORK_TAG, ExistingWorkPolicy.KEEP, request)
  }
}

class PushFetchWork(context: Context, params: WorkerParameters): CoroutineWorker(context, params) {
  companion object {
    private const val MAX_DURATION: Long = 30_000
    private const val WAIT_AFTER_LAST_MESSAGE: Long = 5_000
    private const val CHANNEL_ID = "bubuland_push_fetch"
    private const val NOTIFICATION_ID = 6788
  }

  override suspend fun doWork(): Result {
    withTimeoutOrNull(MAX_DURATION) {
      SimplexService.waitDbMigrationEnds(ChatController)
      if (ChatController.chatModel.chatDbStatus.value != DBMigrationResult.OK) return@withTimeoutOrNull
      // beri waktu agen menyambung dan menerima pesan, lalu berhenti setelah tidak ada pesan baru
      delay(WAIT_AFTER_LAST_MESSAGE)
      while (!isStopped && ChatController.lastMsgReceivedTimestamp + WAIT_AFTER_LAST_MESSAGE > System.currentTimeMillis()) {
        delay(1_000)
      }
    }
    // tidak ada pesan yang ditampilkan (mis. sudah dibaca di app): hapus notifikasi sementara
    NtfManager.cancelPushPlaceholder()
    return Result.success()
  }

  // dipakai WorkManager untuk pekerjaan expedited di Android < 12
  override suspend fun getForegroundInfo(): ForegroundInfo {
    val nm = applicationContext.getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL_ID) == null) {
      nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "bubuLand", NotificationManager.IMPORTANCE_MIN))
    }
    val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
      .setSmallIcon(R.drawable.ntf_service_icon)
      .setContentTitle("bubuLand")
      .setPriority(NotificationCompat.PRIORITY_MIN)
      .setSilent(true)
      .build()
    return ForegroundInfo(NOTIFICATION_ID, notification)
  }
}
