package com.upi.announcer

import android.Manifest
import android.app.DatePickerDialog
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
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {

    private lateinit var contentContainer: FrameLayout
    private var currentTab = 0
    private var historyTimeFilter = "TODAY" // TODAY, MONTH, YEAR, CUSTOM
    private var customDateFilter = ""
    private var historyAppFilter = "All Apps"

    private val emeraldPrimary = Color.parseColor("#0D8A58")
    private val emeraldLight = Color.parseColor("#E7F6EF")
    private val bgGray = Color.parseColor("#F4F6F8")

    private val uiReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            renderCurrentTab()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createTestChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgGray)
        }

        contentContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val bottomNav = BottomNavigationView(this).apply {
            setBackgroundColor(Color.WHITE)
            menu.add(0, 0, 0, "Home").setIcon(android.R.drawable.ic_btn_speak_now)
            menu.add(0, 1, 1, "History").setIcon(android.R.drawable.ic_menu_recent_history)
            menu.add(0, 2, 2, "Test Lab").setIcon(android.R.drawable.ic_menu_manage)
            menu.add(0, 3, 3, "Settings").setIcon(android.R.drawable.ic_menu_preferences)

            setOnItemSelectedListener { item ->
                currentTab = item.itemId
                renderCurrentTab()
                true
            }
        }

        root.addView(contentContainer)
        root.addView(bottomNav)
        setContentView(root)
        renderCurrentTab()
    }

    private fun renderCurrentTab() {
        contentContainer.removeAllViews()
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(24))
        }

        when (currentTab) {
            0 -> buildHomeScreen(page)
            1 -> buildHistoryScreen(page)
            2 -> buildTestLabScreen(page)
            3 -> buildSettingsScreen(page)
        }
        scroll.addView(page)
        contentContainer.addView(scroll)
    }

    // ==================== SCREEN 1: HOME ====================
    private fun buildHomeScreen(root: LinearLayout) {
        val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
        val hasAccess = isNotificationServiceEnabled()

        root.addView(makeTitle("UPI Voice Announcer"))

        // 1. Status Card
        val statusCard = makeCard(if (hasAccess) emeraldPrimary else Color.parseColor("#D32F2F")).apply {
            setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        val statusText = TextView(this).apply {
            text = if (hasAccess) "✓  Soundbox Active • Listening for Payments"
            else "⚠  Permission Off • Tap here to Enable Soundbox"
            setTextColor(Color.WHITE)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        statusCard.addView(statusText)
        root.addView(statusCard)

        // 2. Today's Total Hero Card
        val (todayTotal, todayCount) = calculateStats("TODAY")
        val heroCard = makeCard(emeraldPrimary)
        val heroBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        heroBox.addView(TextView(this).apply {
            text = "Today's Total"
            setTextColor(Color.parseColor("#D0F0E2"))
            textSize = 14f
        })
        heroBox.addView(TextView(this).apply {
            text = "₹ ${formatNumber(todayTotal)}"
            setTextColor(Color.WHITE)
            textSize = 36f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(4))
        })
        heroBox.addView(TextView(this).apply {
            text = "$todayCount Payments Received Today"
            setTextColor(Color.parseColor("#E0F7EC"))
            textSize = 13f
        })
        heroCard.addView(heroBox)
        root.addView(heroCard)

        // 3. Last Payment & Repeat Voice Card
        val lastCard = makeCard(Color.WHITE)
        val lastBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val arr = JSONArray(getSharedPreferences("upi_history", Context.MODE_PRIVATE).getString("list", "[]"))
        val lastSummary = if (arr.length() > 0) {
            val last = arr.getJSONObject(0)
            "₹${last.getString("amountStr")} • ${last.getString("sender")} (${last.getString("app")})\n${last.getString("dateStr")}"
        } else {
            "No payments yet. Try Test Lab!"
        }

        lastBox.addView(TextView(this).apply {
            text = "Last Payment Received"
            setTextColor(Color.GRAY)
            textSize = 13f
        })
        lastBox.addView(TextView(this).apply {
            text = lastSummary
            setTextColor(Color.BLACK)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(6), 0, dp(12))
        })
        lastBox.addView(MaterialButton(this).apply {
            text = "🔊  Repeat Voice"
            setBackgroundColor(emeraldPrimary)
            setOnClickListener {
                startService(Intent(this@MainActivity, PaymentListenerService::class.java).apply {
                    action = PaymentListenerService.ACTION_REPEAT_LAST
                })
            }
        })
        lastCard.addView(lastBox)
        root.addView(lastCard)

        // 4. Quick Toggles
        root.addView(makeSwitchCard("Soundbox Mode", "Auto Full Volume on payment", prefs.getBoolean("soundbox_boost", true)) {
            prefs.edit().putBoolean("soundbox_boost", it).apply()
        })
        root.addView(makeSwitchCard("Speak Sender Name", "Announce who sent the money", prefs.getBoolean("speak_sender", true)) {
            prefs.edit().putBoolean("speak_sender", it).apply()
        })
    }

    // ==================== SCREEN 2: HISTORY ====================
    private fun buildHistoryScreen(root: LinearLayout) {
        root.addView(makeTitle("Payment History"))

        // Time Filter Chips
        val filterRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val filters = listOf("TODAY" to "Today", "MONTH" to "This Month", "YEAR" to "This Year", "CUSTOM" to "Date")
        for ((key, label) in filters) {
            val btn = MaterialButton(this).apply {
                text = label
                textSize = 12f
                val active = historyTimeFilter == key
                setBackgroundColor(if (active) emeraldPrimary else Color.WHITE)
                setTextColor(if (active) Color.WHITE else Color.BLACK)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(2), 0, dp(2), dp(8))
                }
                setOnClickListener {
                    if (key == "CUSTOM") {
                        val cal = Calendar.getInstance()
                        DatePickerDialog(this@MainActivity, { _, y, m, d ->
                            customDateFilter = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
                                .format(GregorianCalendar(y, m, d).time)
                            historyTimeFilter = "CUSTOM"
                            renderCurrentTab()
                        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                    } else {
                        historyTimeFilter = key
                        renderCurrentTab()
                    }
                }
            }
            filterRow.addView(btn)
        }
        root.addView(filterRow)

        // Summary Bar + Export CSV
        val (totalAmt, totalCnt) = calculateStats(historyTimeFilter)
        val sumCard = makeCard(emeraldLight)
        val sumRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val sumText = TextView(this).apply {
            text = "Total: ₹ ${formatNumber(totalAmt)}\n($totalCnt Payments)"
            setTextColor(Color.BLACK)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnCsv = MaterialButton(this).apply {
            text = "Export CSV"
            setBackgroundColor(emeraldPrimary)
            setOnClickListener { exportCsvShare() }
        }
        sumRow.addView(sumText)
        sumRow.addView(btnCsv)
        sumCard.addView(sumRow)
        root.addView(sumCard)

        // App Filter Spinner
        val apps = arrayOf("All Apps", "GPay", "PhonePe", "Paytm", "MobiKwik", "Bank SMS", "Test Lab")
        val spinner = Spinner(this).apply {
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
        root.addView(spinner)

        // Filtered Transaction List
        val items = getFilteredTransactions(historyTimeFilter)
        if (items.isEmpty()) {
            root.addView(TextView(this).apply {
                text = "\nNo transactions found for this filter."
                gravity = Gravity.CENTER
                setTextColor(Color.GRAY)
            })
            return
        }

        for (obj in items) {
            val rowCard = makeCard(Color.WHITE)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            left.addView(TextView(this).apply {
                text = "${obj.getString("sender")}  •  ${obj.getString("app")}"
                setTextColor(Color.BLACK)
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            })
            left.addView(TextView(this).apply {
                text = obj.getString("dateStr")
                setTextColor(Color.GRAY)
                textSize = 12f
            })
            val right = TextView(this).apply {
                text = "+ ₹${obj.getString("amountStr")}"
                setTextColor(emeraldPrimary)
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
            }
            row.addView(left)
            row.addView(right)
            rowCard.addView(row)
            root.addView(rowCard)
        }
    }

    // ==================== SCREEN 3: TEST LAB ====================
    private fun buildTestLabScreen(root: LinearLayout) {
        root.addView(makeTitle("Test Lab (Simulator)"))

        val titleInput = EditText(this).apply {
            hint = "Notification Title"
            setText("Money Received")
            setBackgroundColor(Color.WHITE)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val bodyInput = EditText(this).apply {
            hint = "Notification Text"
            setText("You have received ₹250 from Amit Kumar via UPI.")
            setBackgroundColor(Color.WHITE)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

        // One-Tap Presets
        val presets = listOf(
            Triple("PhonePe", "Money Received", "You have received ₹500 from Rahul in your Bank Account."),
            Triple("GPay", "Neha Patel paid you ₹750", "₹750 has been deposited in your bank account."),
            Triple("Paytm Biz", "Payment Received", "Received ₹1,200 on Paytm QR from Customer"),
            Triple("Bank SMS", "HDFC Bank Alert", "Rs.2500.00 credited to HDFC Bank A/c XX1234 via UPI"),
            Triple("Request (Ignore)", "Payment Request", "Unknown user has requested ₹999 from you")
        )

        val scrollChips = HorizontalScrollView(this)
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((label, pTitle, pBody) in presets) {
            chipRow.addView(MaterialButton(this).apply {
                text = label
                textSize = 12f
                setBackgroundColor(Color.WHITE)
                setTextColor(Color.BLACK)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, 0, dp(6), dp(8))
                }
                setOnClickListener {
                    titleInput.setText(pTitle)
                    bodyInput.setText(pBody)
                }
            })
        }
        scrollChips.addView(chipRow)
        root.addView(scrollChips)

        val formCard = makeCard(Color.WHITE)
        val formBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        formBox.addView(TextView(this).apply { text = "Notification Title"; setTypeface(null, Typeface.BOLD) })
        formBox.addView(titleInput)
        formBox.addView(TextView(this).apply { text = "\nNotification Text"; setTypeface(null, Typeface.BOLD) })
        formBox.addView(bodyInput)

        formBox.addView(MaterialButton(this).apply {
            text = "🔔  Send Real Test Notification"
            setBackgroundColor(emeraldPrimary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(14)
            }
            setOnClickListener {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val notif = NotificationCompat.Builder(this@MainActivity, "upi_test_lab")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(titleInput.text.toString())
                    .setContentText(bodyInput.text.toString())
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .build()
                nm.notify((System.currentTimeMillis() % 10000).toInt(), notif)
            }
        })
        formCard.addView(formBox)
        root.addView(formCard)

        // Live Detection Log Box
        val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
        val logMsg = prefs.getString("last_test_log", "Ready to test. Tap 'Send Real Test Notification' above.")
        val logCard = makeCard(Color.parseColor("#1E293B"))
        logCard.addView(TextView(this).apply {
            text = "LIVE DETECTION LOG\n\n$logMsg"
            setTextColor(Color.parseColor("#34D399"))
            textSize = 13f
            setPadding(dp(16), dp(16), dp(16), dp(16))
        })
        root.addView(logCard)
    }

    // ==================== SCREEN 4: SETTINGS ====================
    private fun buildSettingsScreen(root: LinearLayout) {
        val prefs = getSharedPreferences("upi_prefs", Context.MODE_PRIVATE)
        root.addView(makeTitle("Settings"))

        // Voice Language & Speed
        val voiceCard = makeCard(Color.WHITE)
        val vBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        vBox.addView(TextView(this).apply {
            text = "Voice & Audio Settings"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
        })

        val langLabels = arrayOf("English (India)", "Hindi (हिंदी)", "Gujarati (ગુજરાતી)")
        val langCodes = arrayOf("en", "hi", "gu")
        val currentLang = prefs.getString("voice_lang", "en")
        val langSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, langLabels)
            setSelection(langCodes.indexOf(currentLang).coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    prefs.edit().putString("voice_lang", langCodes[pos]).apply()
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        vBox.addView(langSpinner)

        val seekBar = SeekBar(this).apply {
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
        vBox.addView(TextView(this).apply { text = "\nVoice Speed"; textSize = 13f })
        vBox.addView(seekBar)

        vBox.addView(MaterialButton(this).apply {
            text = "🔊  Test Voice"
            setBackgroundColor(emeraldPrimary)
            setOnClickListener {
                startService(Intent(this@MainActivity, PaymentListenerService::class.java).apply {
                    action = PaymentListenerService.ACTION_TEST_VOICE
                })
            }
        })
        voiceCard.addView(vBox)
        root.addView(voiceCard)

        // Allowed Payment Apps
        val appCard = makeCard(Color.WHITE)
        val aBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        aBox.addView(TextView(this).apply {
            text = "Allowed Payment Apps"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        })
        val appOptions = listOf(
            "phonepe" to "PhonePe / PhonePe Business",
            "gpay" to "Google Pay / GPay Business",
            "paytm" to "Paytm / Paytm Business",
            "mobikwik" to "MobiKwik / Pocket UPI",
            "others" to "BharatPe / BHIM / Amazon Pay",
            "sms" to "Bank SMS (Messages)"
        )
        for ((key, label) in appOptions) {
            aBox.addView(CheckBox(this).apply {
                text = label
                isChecked = prefs.getBoolean("allow_$key", true)
                setOnCheckedChangeListener { _, checked ->
                    prefs.edit().putBoolean("allow_$key", checked).apply()
                }
            })
        }
        appCard.addView(aBox)
        root.addView(appCard)

        // Background Battery Protection
        root.addView(MaterialButton(this).apply {
            text = "🔋  Disable Battery Optimization (Keep Alive 24/7)"
            setBackgroundColor(Color.parseColor("#334155"))
            setOnClickListener {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:$packageName")
                    })
                } else {
                    Toast.makeText(this@MainActivity, "Already protected 24/7!", Toast.LENGTH_SHORT).show()
                }
            }
        })
    }

    // ==================== HELPERS ====================
    private fun getFilteredTransactions(mode: String): List<org.json.JSONObject> {
        val arr = JSONArray(getSharedPreferences("upi_history", Context.MODE_PRIVATE).getString("list", "[]"))
        val out = mutableListOf<org.json.JSONObject>()
        val nowCal = Calendar.getInstance()
        val itemCal = Calendar.getInstance()

        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val appName = obj.getString("app")
            if (historyAppFilter != "All Apps" && !appName.equals(historyAppFilter, true)) continue

            itemCal.timeInMillis = obj.getLong("ts")
            val matchTime = when (mode) {
                "TODAY" -> nowCal.get(Calendar.YEAR) == itemCal.get(Calendar.YEAR) &&
                        nowCal.get(Calendar.DAY_OF_YEAR) == itemCal.get(Calendar.DAY_OF_YEAR)
                "MONTH" -> nowCal.get(Calendar.YEAR) == itemCal.get(Calendar.YEAR) &&
                        nowCal.get(Calendar.MONTH) == itemCal.get(Calendar.MONTH)
                "YEAR" -> nowCal.get(Calendar.YEAR) == itemCal.get(Calendar.YEAR)
                "CUSTOM" -> obj.getString("dateStr").startsWith(customDateFilter)
                else -> true
            }
            if (matchTime) out.add(obj)
        }
        return out
    }

    private fun calculateStats(mode: String): Pair<Double, Int> {
        val list = getFilteredTransactions(mode)
        var sum = 0.0
        for (o in list) sum += o.getDouble("amount")
        return Pair(sum, list.size)
    }

    private fun exportCsvShare() {
        val list = getFilteredTransactions(historyTimeFilter)
        val sb = StringBuilder("Date & Time,Sender,App,Amount (INR)\n")
        for (o in list) {
            sb.append("\"${o.getString("dateStr")}\",\"${o.getString("sender")}\",\"${o.getString("app")}\",${o.getString("amountStr")}\n")
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_SUBJECT, "UPI Payment History ($historyTimeFilter)")
            putExtra(Intent.EXTRA_TEXT, sb.toString())
        }
        startActivity(Intent.createChooser(shareIntent, "Share Payment Hisab"))
    }

    private fun isNotificationServiceEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        return flat.contains(packageName)
    }

    private fun makeTitle(t: String) = TextView(this).apply {
        text = t
        textSize = 22f
        setTextColor(Color.BLACK)
        setTypeface(null, Typeface.BOLD)
        setPadding(0, 0, 0, dp(12))
    }

    private fun makeCard(bg: Int) = MaterialCardView(this).apply {
        setCardBackgroundColor(bg)
        radius = dp(14).toFloat()
        cardElevation = dp(2).toFloat()
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        }
    }

    private fun makeSwitchCard(title: String, sub: String, checked: Boolean, onToggle: (Boolean) -> Unit): View {
        val card = makeCard(Color.WHITE)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(this).apply { text = title; setTextColor(Color.BLACK); textSize = 15f; setTypeface(null, Typeface.BOLD) })
        col.addView(TextView(this).apply { text = sub; setTextColor(Color.GRAY); textSize = 12f })
        val sw = MaterialSwitch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }
        row.addView(col)
        row.addView(sw)
        card.addView(row)
        return card
    }

    private fun formatNumber(v: Double): String =
        if (v % 1.0 == 0.0) String.format(Locale("en", "IN"), "%,.0f", v)
        else String.format(Locale("en", "IN"), "%,.2f", v)

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun createTestChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel("upi_test_lab", "UPI Test Lab", NotificationManager.IMPORTANCE_HIGH)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(this, uiReceiver, IntentFilter("com.upi.announcer.REFRESH_UI"), ContextCompat.RECEIVER_NOT_EXPORTED)
        renderCurrentTab()
    }

    override fun onPause() {
        unregisterReceiver(uiReceiver)
        super.onPause()
    }
}
