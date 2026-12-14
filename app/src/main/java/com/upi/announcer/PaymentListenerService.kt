package com.upi.announcer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
    private var previousVolume = -1

    override fun onCreate() {
        super.onCreate()
        startAliveForeground()
        tts = TextToSpeech(this, this)
    }

    private fun startAliveForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "soundbox_alive", "UPI Soundbox Background Service",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notif = NotificationCompat.Builder(this, "soundbox_alive")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("UPI Soundbox Active")
            .setContentText("Listening for incoming UPI & Bank payments")
            .setOngoing(true)
            .build()
        startForeground(999, notif)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            applyVoiceSettings()
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { restoreVolume() }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { restoreVolume() }
            })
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
        tts?.language = locale
        tts?.setSpeechRate(speed)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "ACTION_REPEAT_LAST") {
            val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
            val lastPhrase = prefs.getString("last_phrase", "") ?: ""
            if (lastPhrase.isNotEmpty()) speakOut(lastPhrase)
        } else if (intent?.action == "ACTION_TEST_VOICE") {
            speakOut(buildPhrase("500", "Rahul Kumar"))
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)

        val appCategory = classifyPackage(pkg) ?: return
        if (appCategory != "TEST" && !prefs.getBoolean("allow_$appCategory", true)) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: ""
        val combined = "$title $text$bigText".trim()
        if (combined.isEmpty()) return

        val result = parsePayment(combined)
        if (result == null) {
            saveLog("Ignored: '$title' (Not a valid credit alert)")
            return
        }

        val (amount, sender) = result
        val now = System.currentTimeMillis()
        if (appCategory != "TEST" && amount == lastAmount && (now - lastTime) < 25_000) {
            saveLog("Duplicate Skipped: ₹$amount within 25s")
            return
        }
        lastAmount = amount
        lastTime = now

        val phrase = buildPhrase(amount, sender)
        prefs.edit().putString("last_phrase", phrase).apply()

        saveTransaction(amount, sender, if (appCategory == "TEST") detectLabelFromText(combined) else appCategory)
        saveLog("Detected ₹$amount ($sender) -> Speaking: \"$phrase\"")
        speakOut(phrase)

        sendBroadcast(Intent("com.upi.announcer.DATA_UPDATED").setPackage(packageName))
    }

    private fun classifyPackage(pkg: String): String? {
        return when {
            pkg == packageName -> "TEST"
            pkg.contains("phonepe") -> "PhonePe"
            pkg.contains("paisa") -> "GPay"
            pkg.contains("paytm") -> "Paytm"
            pkg.contains("mobikwik") -> "MobiKwik"
            pkg.contains("bharatpe") || pkg.contains("npci") || pkg.contains("amazon") || pkg.contains("dreamplug") -> "OtherUPI"
            pkg.contains("messaging") || pkg.contains("mms") -> "BankSMS"
            else -> null
        }
    }

    private fun detectLabelFromText(raw: String): String {
        val l = raw.lowercase(Locale.ROOT)
        return when {
            l.contains("gpay") || l.contains("paid you") -> "GPay"
            l.contains("paytm") -> "Paytm"
            l.contains("phonepe") -> "PhonePe"
            l.contains("mobikwik") -> "MobiKwik"
            l.contains("a/c") || l.contains("acct") || l.contains("credited") -> "BankSMS"
            else -> "UPI"
        }
    }

    private fun parsePayment(raw: String): Pair<String, String>? {
        val lower = raw.lowercase(Locale.ROOT)
        val blocked = listOf(
            "requested", "requesting", "debited", "sent to", "paid to",
            "otp", "failed", "declined", "pending", "settled", "total collection", "cashback up to"
        )
        if (blocked.any { lower.contains(it) }) return null

        val positive = listOf("received", "credited", "paid you", "deposited", "collected")
        if (positive.none { lower.contains(it) }) return null

        val amtMatcher = Pattern.compile("(?:₹|Rs\\.?|INR)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)", Pattern.CASE_INSENSITIVE)
            .matcher(raw)
        if (!amtMatcher.find()) return null
        val cleanAmt = amtMatcher.group(1)?.replace(",", "") ?: return null
        val finalAmt = if (cleanAmt.endsWith(".00")) cleanAmt.dropLast(3) else cleanAmt

        var sender = "UPI Customer"
        val fromMatcher = Pattern.compile("(?:from|by)\\s+([A-Za-z0-9 ._@-]{2,25})", Pattern.CASE_INSENSITIVE).matcher(raw)
        val paidYouMatcher = Pattern.compile("^([A-Za-z .]{2,25})\\s+paid you", Pattern.CASE_INSENSITIVE).matcher(raw)
        if (paidYouMatcher.find()) {
            sender = paidYouMatcher.group(1)?.trim() ?: sender
        } else if (fromMatcher.find()) {
            val extracted = fromMatcher.group(1)?.split(" in ", " on ", " via ", " (", " UPI")?.firstOrNull()?.trim()
            if (!extracted.isNullOrEmpty() && !extracted.lowercase(Locale.ROOT).startsWith("vpa")) {
                sender = extracted
            }
        }
        return Pair(finalAmt, sender)
    }

    private fun buildPhrase(amount: String, sender: String): String {
        val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
        val lang = prefs.getString("voice_lang", "en") ?: "en"
        val speakSender = prefs.getBoolean("speak_sender", true) && sender != "UPI Customer"

        return when (lang) {
            "hi" -> if (speakSender) "$sender se$amount rupaye prapt hue" else "$amount rupaye prapt hue"
            "gu" -> if (speakSender) "$sender tarafthi$amount rupiya malya che" else "$amount rupiya malya che"
            else -> if (speakSender) "Rupees $amount received from $sender" else "Rupees $amount received"
        }
    }

    private fun speakOut(phrase: String) {
        applyVoiceSettings()
        val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("soundbox_mode", true)) {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            previousVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, maxVol, 0)
            Handler(Looper.getMainLooper()).postDelayed({ restoreVolume() }, 6000)
        }
        val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "UPI_VOICE") }
        tts?.speak(phrase, TextToSpeech.QUEUE_FLUSH, params, "UPI_VOICE")
    }

    private fun restoreVolume() {
        if (previousVolume >= 0) {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, previousVolume, 0)
            previousVolume = -1
        }
    }

    private fun saveTransaction(amount: String, sender: String, app: String) {
        val prefs = getSharedPreferences("upi_history", Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString("records", "[]"))
        val now = Date()
        val obj = JSONObject().apply {
            put("amount", amount.toDoubleOrNull() ?: 0.0)
            put("amountStr", amount)
            put("sender", sender)
            put("app", app)
            put("ts", now.time)
            put("dayKey", SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(now))
            put("monthKey", SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(now))
            put("yearKey", SimpleDateFormat("yyyy", Locale.getDefault()).format(now))
            put("displayTime", SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(now))
        }
        val updated = JSONArray().apply { put(obj) }
        for (i in 0 until minOf(arr.length(), 499)) updated.put(arr.get(i))
        prefs.edit().putString("records", updated.toString()).apply()
    }

    private fun saveLog(msg: String) {
        val time = SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date())
        getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
            .edit().putString("last_log", "[$time]$msg").apply()
        sendBroadcast(Intent("com.upi.announcer.DATA_UPDATED").setPackage(packageName))
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }
}
