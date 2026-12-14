package com.upi.announcer

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private val emerald = Color.parseColor("#0D9468")
    private val emeraldDark = Color.parseColor("#065F46")
    private val emeraldLight = Color.parseColor("#ECFDF5")
    private val bgGray = Color.parseColor("#F4F6F8")

    private lateinit var contentFrame: FrameLayout
    private var currentTab = 0
    private var historyPeriod = "TODAY"
    private var historyAppFilter = "ALL"

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            renderCurrentTab()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createTestChannel()
        requestNotifPerm()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgGray)
        }

        // Top App Bar
        val topBar = TextView(this).apply {
            text = "  UPI Voice Announcer"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#111827"))
            setBackgroundColor(Color.WHITE)
            setPadding(36, 42, 36, 36)
        }
        root.addView(topBar)

        contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        root.addView(contentFrame)

        // Bottom Navigation Bar (4 Tabs)
        val navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.WHITE)
            setPadding(0, 20, 0, 24)
            elevation = 16f
        }
        val tabs = listOf("Home", "History", "Test Lab", "Settings")
        tabs.forEachIndexed { idx, label ->
            val btn = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    currentTab = idx
                    updateNavColors(navBar)
                    renderCurrentTab()
                }
            }
            navBar.addView(btn)
        }
        root.addView(navBar)
        setContentView(root)

        updateNavColors(navBar)
        renderCurrentTab()
    }

    private fun updateNavColors(navBar: LinearLayout) {
        for (i in 0 until navBar.childCount) {
            val tv = navBar.getChildAt(i) as TextView
            tv.setTextColor(if (i == currentTab) emerald else Color.parseColor("#6B7280"))
        }
    }

    private fun renderCurrentTab() {
        contentFrame.removeAllViews()
        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 32, 36, 48)
        }
        when (currentTab) {
            0 -> buildHomeScreen(container)
            1 -> buildHistoryScreen(container)
            2 -> buildTestLabScreen(container)
            3 -> buildSettingsScreen(container)
        }
        scroll.addView(container)
        contentFrame.addView(scroll)
    }

    // ==================== SCREEN 1: HOME ====================
    private fun buildHomeScreen(box: LinearLayout) {
        val enabled = isNotificationListenerEnabled()
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(if (enabled) emerald else Color.parseColor("#DC2626"), 28f)
            setPadding(36, 32, 36, 32)
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }
        statusCard.addView(TextView(this).apply {
            text = if (enabled) "✓  Soundbox Active • Listening" else "⚠  Notification Access OFF (Tap to Enable)"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        box.addView(statusCard)
        box.addView(space(28))

        // Today's Total Hero Card
        val records = getRecords()
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        var todayTotal = 0.0
        var todayCount = 0
        for (i in 0 until records.length()) {
            val o = records.getJSONObject(i)
            if (o.optString("dayKey") == todayKey) {
                todayTotal += o.optDouble("amount", 0.0)
                todayCount++
            }
        }

        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(emeraldDark, 32f)
            setPadding(40, 40, 40, 40)
        }
        heroCard.addView(TextView(this).apply {
            text = "Today's Total Collection"
            textSize = 15f
            setTextColor(Color.parseColor("#A7F3D0"))
        })
        heroCard.addView(TextView(this).apply {
            text = "₹ ${formatMoney(todayTotal)}"
            textSize = 36f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 8, 0, 8)
        })
        heroCard.addView(TextView(this).apply {
            text = "$todayCount Payments Received Today"
            textSize = 14f
            setTextColor(Color.parseColor("#D1FAE5"))
        })
        box.addView(heroCard)
        box.addView(space(28))

        // Last Payment & Repeat Voice Card
        val lastCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(Color.WHITE, 28f)
            setPadding(36, 32, 36, 32)
        }
        if (records.length() > 0) {
            val last = records.getJSONObject(0)
            lastCard.addView(TextView(this).apply {
                text = "Last Payment: ₹${last.optString("amountStr")}"
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#111827"))
            })
            lastCard.addView(TextView(this).apply {
                text = "${last.optString("sender")} • ${last.optString("app")} • ${last.optString("displayTime")}"
                textSize = 13f
                setTextColor(Color.parseColor("#6B7280"))
                setPadding(0, 6, 0, 20)
            })
        } else {
            lastCard.addView(TextView(this).apply {
                text = "No payments received yet"
                textSize = 16f
                setTextColor(Color.parseColor("#6B7280"))
                setPadding(0, 0, 0, 16)
            })
        }
        val btnRepeat = Button(this).apply {
            text = "🔊  Repeat Last Announcement"
            setBackgroundColor(emerald)
            setTextColor(Color.WHITE)
            setOnClickListener {
                val i = Intent(this@MainActivity, PaymentListenerService::class.java).apply {
                    action = "ACTION_REPEAT_LAST"
                }
                startService(i)
            }
        }
        lastCard.addView(btnRepeat)
        box.addView(lastCard)
        box.addView(space(28))

        // Quick Toggles
        val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
        box.addView(makeSwitchCard("Soundbox Mode (Auto Full Volume)", "Boosts volume to 100% when payment arrives", prefs.getBoolean("soundbox_mode", true)) {
            prefs.edit().putBoolean("soundbox_mode", it).apply()
        })
        box.addView(space(20))
        box.addView(makeSwitchCard("Speak Sender Name", "Announce who sent the payment", prefs.getBoolean("speak_sender", true)) {
            prefs.edit().putBoolean("speak_sender", it).apply()
        })
    }

    // ==================== SCREEN 2: HISTORY ====================
    private fun buildHistoryScreen(box: LinearLayout) {
        val periodRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("TODAY" to "Today", "MONTH" to "This Month", "YEAR" to "This Year", "ALL" to "All Time").forEach { (key, title) ->
            val chip = Button(this).apply {
                text = title
                textSize = 12f
                setBackgroundColor(if (historyPeriod == key) emerald else Color.WHITE)
                setTextColor(if (historyPeriod == key) Color.WHITE else Color.DKGRAY)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(6, 0, 6, 0)
                }
                setOnClickListener {
                    historyPeriod = key
                    renderCurrentTab()
                }
            }
            periodRow.addView(chip)
        }
        box.addView(periodRow)
        box.addView(space(20))

        // App Filter Row
        val apps = listOf("ALL", "GPay", "PhonePe", "Paytm", "MobiKwik", "BankSMS")
        val appSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, apps)
            setSelection(apps.indexOf(historyAppFilter).coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    if (historyAppFilter != apps[pos]) {
                        historyAppFilter = apps[pos]
                        renderCurrentTab()
                    }
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        box.addView(appSpinner)
        box.addView(space(20))

        // Filter Records
        val records = getRecords()
        val now = Date()
        val dKey = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(now)
        val mKey = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(now)
        val yKey = SimpleDateFormat("yyyy", Locale.getDefault()).format(now)

        var sum = 0.0
        val filtered = mutableListOf<org.json.JSONObject>()
        for (i in 0 until records.length()) {
            val o = records.getJSONObject(i)
            val timeOk = when (historyPeriod) {
                "TODAY" -> o.optString("dayKey") == dKey
                "MONTH" -> o.optString("monthKey") == mKey
                "YEAR" -> o.optString("yearKey") == yKey
                else -> true
            }
            val appOk = historyAppFilter == "ALL" || o.optString("app") == historyAppFilter
            if (timeOk && appOk) {
                sum += o.optDouble("amount", 0.0)
                filtered.add(o)
            }
        }

        val summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundBg(emeraldLight, 24f)
            setPadding(32, 28, 32, 28)
            gravity = Gravity.CENTER_VERTICAL
        }
        val sumText = TextView(this).apply {
            text = "Total: ₹ ${formatMoney(sum)} (${filtered.size} txns)"
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(emeraldDark)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnCsv = Button(this).apply {
            text = "Export CSV"
            setBackgroundColor(emerald)
            setTextColor(Color.WHITE)
            setOnClickListener { exportCsv(filtered) }
        }
        summaryCard.addView(sumText)
        summaryCard.addView(btnCsv)
        box.addView(summaryCard)
        box.addView(space(24))

        if (filtered.isEmpty()) {
            box.addView(TextView(this).apply {
                text = "No transactions found for selected filter."
                setTextColor(Color.GRAY)
            })
        } else {
            filtered.forEach { item ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    background = roundBg(Color.WHITE, 20f)
                    setPadding(28, 24, 28, 24)
                    gravity = Gravity.CENTER_VERTICAL
                }
                val left = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                left.addView(TextView(this).apply {
                    text = "${item.optString("sender")} (${item.optString("app")})"
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#111827"))
                })
                left.addView(TextView(this).apply {
                    text = item.optString("displayTime")
                    textSize = 12f
                    setTextColor(Color.GRAY)
                })
                val right = TextView(this).apply {
                    text = "+ ₹${item.optString("amountStr")}"
                    textSize = 17f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(emerald)
                }
                row.addView(left)
                row.addView(right)
                box.addView(row)
                box.addView(space(14))
            }
        }
    }

    // ==================== SCREEN 3: TEST LAB ====================
    private fun buildTestLabScreen(box: LinearLayout) {
        val titleInput = EditText(this).apply {
            hint = "Notification Title"
            setText("Money Received")
            background = roundBg(Color.WHITE, 18f)
            setPadding(28, 24, 28, 24)
        }
        val bodyInput = EditText(this).apply {
            hint = "Notification Text"
            setText("You have received ₹250 from Amit Kumar via UPI.")
            background = roundBg(Color.WHITE, 18f)
            setPadding(28, 24, 28, 24)
        }

        val presets = listOf(
            Triple("PhonePe", "Money Received", "You have received ₹350 from Neha Patel in your Bank Account."),
            Triple("GPay", "Rohan paid you ₹500", "₹500 has been deposited in your bank account."),
            Triple("Paytm Biz", "Payment Received", "Received ₹1,200 on Paytm QR from Customer"),
            Triple("Bank SMS", "HDFC Bank Alert", "Rs.750.00 credited to HDFC Bank A/c XX1234 from VPA jay@okicici"),
            Triple("Fake Request", "Payment Request", "Rohan has requested ₹900 from you")
        )

        val presetGrid = GridLayout(this).apply { columnCount = 3 }
        presets.forEach { (label, pTitle, pBody) ->
            val b = Button(this).apply {
                text = label
                textSize = 12f
                setOnClickListener {
                    titleInput.setText(pTitle)
                    bodyInput.setText(pBody)
                }
            }
            presetGrid.addView(b)
        }

        box.addView(TextView(this).apply {
            text = "One-Tap App Presets"
            setTypeface(null, Typeface.BOLD)
            textSize = 15f
        })
        box.addView(presetGrid)
        box.addView(space(20))
        box.addView(titleInput)
        box.addView(space(16))
        box.addView(bodyInput)
        box.addView(space(24))

        val btnSend = Button(this).apply {
            text = "🔔  Send Real Test Notification"
            setBackgroundColor(emerald)
            setTextColor(Color.WHITE)
            setPadding(0, 28, 0, 28)
            setOnClickListener {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val notif = NotificationCompat.Builder(this@MainActivity, "upi_test_sim")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(titleInput.text.toString())
                    .setContentText(bodyInput.text.toString())
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .build()
                nm.notify((System.currentTimeMillis() % 10000).toInt(), notif)
            }
        }
        box.addView(btnSend)
        box.addView(space(28))

        val logText = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
            .getString("last_log", "Waiting for test notification...")
        val logBox = TextView(this).apply {
            text = "Live Detection Log:\n$logText"
            setTextColor(Color.parseColor("#34D399"))
            background = roundBg(Color.parseColor("#111827"), 22f)
            setPadding(32, 28, 32, 28)
            textSize = 13f
        }
        box.addView(logBox)
    }

    // ==================== SCREEN 4: SETTINGS ====================
    private fun buildSettingsScreen(box: LinearLayout) {
        val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)

        // Language Selection
        val langCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(Color.WHITE, 24f)
            setPadding(32, 28, 32, 28)
        }
        langCard.addView(TextView(this).apply {
            text = "Voice Language & Speed"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
        })

        val langGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val langs = listOf("en" to "English", "hi" to "Hindi", "gu" to "Gujarati")
        val savedLang = prefs.getString("voice_lang", "en")
        langs.forEach { (code, name) ->
            val rb = RadioButton(this).apply {
                text = name
                isChecked = savedLang == code
                setOnClickListener { prefs.edit().putString("voice_lang", code).apply() }
            }
            langGroup.addView(rb)
        }
        langCard.addView(langGroup)

        val seek = SeekBar(this).apply {
            max = 15
            progress = ((prefs.getFloat("voice_speed", 1.0f) - 0.5f) * 10).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    prefs.edit().putFloat("voice_speed", 0.5f + (p / 10f)).apply()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        langCard.addView(TextView(this).apply { text = "Voice Speed"; setPadding(0, 16, 0, 4) })
        langCard.addView(seek)

        val btnTestVoice = Button(this).apply {
            text = "▶  Test Voice Now"
            setBackgroundColor(emerald)
            setTextColor(Color.WHITE)
            setOnClickListener {
                startService(Intent(this@MainActivity, PaymentListenerService::class.java).apply {
                    action = "ACTION_TEST_VOICE"
                })
            }
        }
        langCard.addView(btnTestVoice)
        box.addView(langCard)
        box.addView(space(24))

        // Allowed Payment Apps
