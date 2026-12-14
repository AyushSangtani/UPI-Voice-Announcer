package com.upi.announcer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern

class PaymentListenerService : NotificationListenerService(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var lastAmount = ""
    private var lastTime = 0L

    companion object {
        const val ACTION_REPEAT_LAST = "com.upi.announcer.REPEAT_LAST"
        const val ACTION_TEST_VOICE = "com.upi.announcer.TEST_VOICE"

        val APP_GROUPS = mapOf(
            "phonepe" to listOf("com.phonepe.app", "com.phonepe.app.business"),
            "gpay" to listOf("com.google.android.apps.nbu.paisa.user", "com.google.android.apps.nbu.paisa.merchant"),
            "paytm" to listOf("net.one97.paytm", "com.paytm.merchants"),
            "mobikwik" to listOf("com.mobikwik_new", "com.mobikwik_new.merchant"),
            "others" to listOf("in.org.npci.upiapp", "com.bharatpe.app", "in.amazon.mShop.android.shopping", "com.dreamplug.androidapp"),
            "sms" to listOf("com.google.android.apps.messaging", "com.android.mms", "com.samsung.android.messaging")
        )
    }

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        startAliveForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_REPEAT_LAST -> {
                val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
                val lastPhrase = prefs.getString("last_spoken_phrase", "") ?: ""
                if (lastPhrase.isNotEmpty()) speakWithSoundboxBoost(lastPhrase)
            }
            ACTION_TEST_VOICE -> {
                speakWithSoundboxBoost(buildPhrase("500", "Rahul Kumar"))
            }
        }
        return Service.START_STICKY
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            applyVoiceSettings()
        }
    }

    private fun applyVoiceSettings() {
        val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
        val lang = prefs.getString("voice_lang", "en") ?: "en"
        val speed = prefs.getFloat("voice_speed", 1.0f)

        val locale = when (lang) {
            "hi" -> Locale("hi", "IN")
            "gu" -> Locale("gu", "IN")
            else -> Locale("en", "IN")
        }
        val res = tts?.setLanguage(locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.language = Locale("en", "IN")
        }
        tts?.setSpeechRate(speed)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (!isPackageAllowed(pkg)) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: ""
        val combined = "$title $text $bigText".trim()

        val result = parseNotification(combined, title)
        saveTestLog(result.logMessage, result.isValid)

        if (!result.isValid || result.amount == null) return

        // 25-second duplicate cooldown (except for test notifications)
        val now = System.currentTimeMillis()
        if (pkg != packageName && result.amount == lastAmount && (now - lastTime) < 25_000) {
            saveTestLog("Ignored: Duplicate ₹${result.amount} within 25s", false)
            return
        }
        lastAmount = result.amount
        lastTime = now

        val appLabel = getFriendlyAppName(pkg, title)
        val phrase = buildPhrase(result.amount, result.sender)

        getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
            .edit().putString("last_spoken_phrase", phrase).apply()

        speakWithSoundboxBoost(phrase)
        saveTransaction(appLabel, result.amount, result.sender)
        sendBroadcast(Intent("com.upi.announcer.REFRESH_UI"))
    }

    private fun isPackageAllowed(pkg: String): Boolean {
        if (pkg == packageName) return true // Test Lab always allowed
        val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
        for ((groupKey, pkgs) in APP_GROUPS) {
            if (pkg in pkgs) {
                return prefs.getBoolean("allow_$groupKey", true)
            }
        }
        return false
    }

    private data class ParseResult(val isValid: Boolean, val amount: String?, val sender: String, val logMessage: String)

    private fun parseNotification(raw: String, title: String): ParseResult {
        val lower = raw.lowercase(Locale.ROOT)
        val blocked = listOf(
            "requested", "requesting", "debited", "sent to", "paid to",
            "otp", "failed", "declined", "pending", "settled", "total collection", "cashback up to"
        )
        val matchedBlock = blocked.firstOrNull { lower.contains(it) }
        if (matchedBlock != null) {
            return ParseResult(false, null, "", "Status: Ignored ❌\nReason: Blocked keyword '$matchedBlock' found")
        }

        val positive = listOf("received", "credited", "paid you", "deposited", "collected")
        if (positive.none { lower.contains(it) }) {
            return ParseResult(false, null, "", "Status: Ignored ❌\nReason: No credit/received keyword found")
        }

        val amtMatcher = Pattern.compile("(?:₹|Rs\\.?|INR)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)", Pattern.CASE_INSENSITIVE)
            .matcher(raw)
        if (!amtMatcher.find()) {
            return ParseResult(false, null, "", "Status: Ignored ❌\nReason: No currency amount found")
        }

        val cleanAmt = amtMatcher.group(1)?.replace(",", "")?.let {
            if (it.endsWith(".00")) it.dropLast(3) else it
        } ?: return ParseResult(false, null, "", "Status: Ignored ❌")

        val sender = extractSender(raw, title)
        val phrase = buildPhrase(cleanAmt, sender)
        return ParseResult(
            true, cleanAmt, sender,
            "Status: Valid Payment Detected ✅\nAmount: ₹$cleanAmt | Sender: $sender\nAction: Speaking '$phrase'"
        )
    }

    private fun extractSender(raw: String, title: String): String {
        val paidYou = Pattern.compile("^([A-Za-z0-9 .]+?)\\s+paid you", Pattern.CASE_INSENSITIVE).matcher(title)
        if (paidYou.find()) return paidYou.group(1)?.trim() ?: "UPI Customer"

        val fromMatch = Pattern.compile("from\\s+([A-Za-z0-9 .@]+?)(?:\\s+(?:in|on|via|to|upi|ref)|[.,]|$)", Pattern.CASE_INSENSITIVE)
            .matcher(raw)
        if (fromMatch.find()) {
            val name = fromMatch.group(1)?.trim() ?: ""
            if (name.length in 2..28) return name
        }
        return "UPI Payment"
    }

    private fun buildPhrase(amount: String, sender: String): String {
        val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
        val lang = prefs.getString("voice_lang", "en") ?: "en"
        val speakSender = prefs.getBoolean("speak_sender", true)
        val hasSender = speakSender && sender.isNotEmpty() && sender != "UPI Payment"

        return when (lang) {
            "hi" -> if (hasSender) "$sender se $amount rupaye prapt hue" else "$amount rupaye prapt hue"
            "gu" -> if (hasSender) "$sender tarafthi $amount rupiya malya che" else "$amount rupiya malya che"
            else -> if (hasSender) "Rupees $amount received from $sender" else "Rupees $amount received"
        }
    }

    private fun speakWithSoundboxBoost(phrase: String) {
        applyVoiceSettings()
        val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
        val boost = prefs.getBoolean("soundbox_boost", true)
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val originalVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)

        if (boost) {
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxVol, 0)
        }

        tts?.speak(phrase, TextToSpeech.QUEUE_ADD, null, "UPI_SOUND")

        if (boost) {
            Handler(Looper.getMainLooper()).postDelayed({
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, originalVol, 0)
            }, 4500)
        }
    }

    private fun getFriendlyAppName(pkg: String, title: String): String = when {
        pkg.contains("phonepe") -> "PhonePe"
        pkg.contains("paisa") -> "GPay"
        pkg.contains("paytm") -> "Paytm"
        pkg.contains("mobikwik") -> "MobiKwik"
        pkg.contains("bharatpe") -> "BharatPe"
        pkg.contains("messaging") || pkg.contains("mms") -> "Bank SMS"
        pkg == packageName -> "Test Lab"
        else -> title.ifEmpty { "UPI" }
    }

    private fun saveTransaction(app: String, amount: String, sender: String) {
        val prefs = getSharedPreferences("upi_history", Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString("list", "[]"))
        val now = System.currentTimeMillis()
        val obj = JSONObject().apply {
            put("amount", amount.toDoubleOrNull() ?: 0.0)
            put("amountStr", amount)
            put("app", app)
            put("sender", sender)
            put("ts", now)
            put("dateStr", SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(now)))
        }
        val updated = JSONArray().apply { put(obj) }
        for (i in 0 until minOf(arr.length(), 499)) updated.put(arr.get(i))
        prefs.edit().putString("list", updated.toString()).apply()
    }

    private fun saveTestLog(msg: String, valid: Boolean) {
        getSharedPreferences("upi_prefs", Context.MODE_PRIVATE).edit()
            .putString("last_test_log", msg)
            .putBoolean("last_test_valid", valid)
            .apply()
        sendBroadcast(Intent("com.upi.announcer.REFRESH_UI"))
    }

    private fun startAliveForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel("upi_alive", "Soundbox Active Service", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
            val notif = NotificationCompat.Builder(this, "upi_alive")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("UPI Soundbox Active")
                .setContentText("Listening for incoming payment alerts")
                .setOngoing(true)
                .build()
            startForeground(999, notif)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = super.onBind(intent)

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }
}
