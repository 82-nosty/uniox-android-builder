package kr.uniox.driver

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.bluetooth.*
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.view.Gravity
import android.view.View
import android.widget.*
import java.util.UUID

class MainActivity : Activity() {

    private val svcUuid = UUID.fromString("4fafc201-1fb5-459e-8fcc-c5c9c331914b")
    private val txUuid  = UUID.fromString("beb5483e-36e1-4688-b7f5-ea07361b26a8")
    private val rxUuid  = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    private val cccdUuid = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private val mainHandler = Handler(Looper.getMainLooper())
    private var btAdapter: BluetoothAdapter? = null
    private var gatt: BluetoothGatt? = null
    private var rxChar: BluetoothGattCharacteristic? = null
    private var isConnected = false
    private var scanning = false
    private var lastAlarmNotified = false
    private var needCheck = false
    private var sensorOk = true
    private var lastCheckedTime = "-"

    private lateinit var statusDot: View
    private lateinit var tvConnStatus: TextView
    private lateinit var tvRssi: TextView
    private lateinit var alarmCard: LinearLayout
    private lateinit var tvAlarmState: TextView
    private lateinit var tvSuspicion: TextView
    private lateinit var progressSuspicion: ProgressBar
    private lateinit var tvTemp: TextView
    private lateinit var tvHum: TextView
    private lateinit var tvDoor: TextView
    private lateinit var btnCheckDone: Button
    private lateinit var tvLastChecked: TextView
    private lateinit var btnClear: Button
    private lateinit var btnTest: Button
    private lateinit var btnOpen: Button
    private lateinit var btnClose: Button
    private lateinit var seekSens: SeekBar
    private lateinit var tvSensVal: TextView
    private lateinit var switchHeat: Switch
    private lateinit var seekThresh: SeekBar
    private lateinit var tvThreshVal: TextView
    private lateinit var btnSaveCfg: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createNotificationChannel()
        buildUi()

        val bm = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        btAdapter = bm.adapter
        requestBlePermissions()
    }

    private fun cardBg(colorHex: String, radiusDp: Int = 14): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(colorHex))
            cornerRadius = radiusDp * resources.displayMetrics.density
            setStroke((1 * resources.displayMetrics.density).toInt(), Color.parseColor("#263143"))
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun makeCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = cardBg("#111827")
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun makeBtn(label: String, bgHex: String): Button = Button(this).apply {
        text = label
        setTextColor(Color.WHITE)
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        isAllCaps = false
        background = GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = dp(8).toFloat()
        }
        setPadding(dp(12), dp(10), dp(12), dp(10))
        isEnabled = false
        alpha = 0.45f
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B1120"))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }

        val title = TextView(this).apply {
            text = "UNIOX Guard"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F1F5F9"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        root.addView(title)

        // 연결 상태 카드
        val connCard = makeCard().apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#F59E0B"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply { rightMargin = dp(8) }
        }
        tvConnStatus = TextView(this).apply {
            text = "UNIOX-BUS 검색 중"
            textSize = 14f
            setTextColor(Color.parseColor("#F1F5F9"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvRssi = TextView(this).apply {
            text = "-- dBm"
            textSize = 12f
            setTextColor(Color.parseColor("#94A3B8"))
        }
        connCard.addView(statusDot)
        connCard.addView(tvConnStatus)
        connCard.addView(tvRssi)
        root.addView(connCard)

        // 경보 및 의심도 카드
        alarmCard = makeCard()
        tvAlarmState = TextView(this).apply {
            text = "안전 대기"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#22C55E"))
        }
        val suspRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10); bottomMargin = dp(4) }
        }
        val suspLabel = TextView(this).apply {
            text = "AI 의심도"
            textSize = 12f
            setTextColor(Color.parseColor("#94A3B8"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvSuspicion = TextView(this).apply {
            text = "0%"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F1F5F9"))
        }
        suspRow.addView(suspLabel)
        suspRow.addView(tvSuspicion)
        progressSuspicion = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }
        alarmCard.addView(tvAlarmState)
        alarmCard.addView(suspRow)
        alarmCard.addView(progressSuspicion)
        btnCheckDone = makeBtn("마지막 하차 확인 완료", "#D97706").apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
            setOnClickListener {
                sendCommand("CHECK:DONE")
                val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                lastCheckedTime = fmt.format(java.util.Date())
                needCheck = false
                visibility = View.GONE
                tvLastChecked.text = "최근 확인 완료: $lastCheckedTime"
                tvLastChecked.visibility = View.VISIBLE
            }
        }
        tvLastChecked = TextView(this).apply {
            text = ""
            textSize = 12f
            setTextColor(Color.parseColor("#94A3B8"))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
        }
        alarmCard.addView(btnCheckDone)
        alarmCard.addView(tvLastChecked)
        root.addView(alarmCard)

        // 환경 타일 3개
        val metricsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        fun makeTile(label: String, out: (TextView) -> Unit): LinearLayout {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = cardBg("#111827", 12)
                setPadding(dp(8), dp(12), dp(8), dp(12))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(6)
                }
            }
            val l = TextView(this).apply { text = label; textSize = 11f; setTextColor(Color.parseColor("#94A3B8")) }
            val v = TextView(this).apply { text = "--"; textSize = 17f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE) }
            out(v)
            box.addView(l)
            box.addView(v)
            return box
        }
        metricsRow.addView(makeTile("차내 온도") { tvTemp = it })
        metricsRow.addView(makeTile("차내 습도") { tvHum = it })
        metricsRow.addView(makeTile("출입문") { tvDoor = it })
        root.addView(metricsRow)

        // 원격 제어 카드
        val ctrlCard = makeCard()
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
        }
        btnClear = makeBtn("원격 경보 해제", "#EF4444").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
            setOnClickListener { sendCommand("CLEAR") }
        }
        btnTest = makeBtn("테스트 경보", "#F59E0B").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { sendCommand("TEST") }
        }
        row1.addView(btnClear)
        row1.addView(btnTest)

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnOpen = makeBtn("출입문 열기", "#1E293B").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
            setOnClickListener { sendCommand("DOOR:OPEN") }
        }
        btnClose = makeBtn("출입문 닫기", "#1E293B").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { sendCommand("DOOR:CLOSE") }
        }
        row2.addView(btnOpen)
        row2.addView(btnClose)
        ctrlCard.addView(row1)
        ctrlCard.addView(row2)
        root.addView(ctrlCard)

        // 감도 및 폭염 연동 설정 카드
        val cfgCard = makeCard()
        val cfgTitle = TextView(this).apply {
            text = "감도 및 폭염 연동 설정"
            textSize = 14f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        tvSensVal = TextView(this).apply { text = "기본 감도: 3단계"; textSize = 13f; setTextColor(Color.parseColor("#CBD5E1")) }
        seekSens = SeekBar(this).apply {
            max = 4; progress = 2
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, f: Boolean) { tvSensVal.text = "기본 감도: ${p + 1}단계" }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        switchHeat = Switch(this).apply {
            text = "폭염 시 감도 자동 상향"
            isChecked = true
            setTextColor(Color.parseColor("#CBD5E1"))
        }
        tvThreshVal = TextView(this).apply { text = "폭염 기준 온도: 30°C"; textSize = 13f; setTextColor(Color.parseColor("#CBD5E1")) }
        seekThresh = SeekBar(this).apply {
            max = 25; progress = 10 // 20~45°C
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, f: Boolean) { tvThreshVal.text = "폭염 기준 온도: ${20 + p}°C" }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        btnSaveCfg = makeBtn("설정 저장", "#0284C7").apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
            setOnClickListener {
                val sens = seekSens.progress + 1
                val boost = if (switchHeat.isChecked) 1 else 0
                val thresh = 20 + seekThresh.progress
                sendCommand("CFG:$sens,$boost,$thresh.0")
                Toast.makeText(this@MainActivity, "설정을 전송했습니다", Toast.LENGTH_SHORT).show()
            }
        }
        cfgCard.addView(cfgTitle)
        cfgCard.addView(tvSensVal)
        cfgCard.addView(seekSens)
        cfgCard.addView(switchHeat)
        cfgCard.addView(tvThreshVal)
        cfgCard.addView(seekThresh)
        cfgCard.addView(btnSaveCfg)
        root.addView(cfgCard)

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun setControlsEnabled(enabled: Boolean) {
        listOf(btnClear, btnTest, btnOpen, btnClose, btnSaveCfg).forEach {
            it.isEnabled = enabled
            it.alpha = if (enabled) 1.0f else 0.45f
        }
    }

    private fun requestBlePermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_SCAN)
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) startScan() else requestPermissions(missing.toTypedArray(), 100)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        startScan()
    }

    @SuppressLint("MissingPermission")
    private fun startScan() {
        val scanner = btAdapter?.bluetoothLeScanner ?: return
        if (scanning) return
        scanning = true
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(svcUuid)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(listOf(filter), settings, scanCallback)
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (!scanning) return
            scanning = false
            btAdapter?.bluetoothLeScanner?.stopScan(this)
            mainHandler.post {
                tvConnStatus.text = "연결 중"
                tvRssi.text = "${result.rssi} dBm"
            }
            gatt = result.device.connectGatt(this@MainActivity, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                isConnected = true
                mainHandler.post {
                    tvConnStatus.text = "UNIOX-BUS 연결됨"
                    (statusDot.background as GradientDrawable).setColor(Color.parseColor("#22C55E"))
                    setControlsEnabled(true)
                }
                g.discoverServices()
                scheduleRssiRead()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                isConnected = false
                rxChar = null
                mainHandler.post {
                    tvConnStatus.text = "연결 끊김 · 재검색 중"
                    (statusDot.background as GradientDrawable).setColor(Color.parseColor("#F59E0B"))
                    setControlsEnabled(false)
                }
                g.close()
                mainHandler.postDelayed({ startScan() }, 1000)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val svc = g.getService(svcUuid) ?: return
            rxChar = svc.getCharacteristic(rxUuid)
            val txChar = svc.getCharacteristic(txUuid) ?: return
            g.setCharacteristicNotification(txChar, true)
            txChar.getDescriptor(cccdUuid)?.let {
                it.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                g.writeDescriptor(it)
            }
        }

        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                mainHandler.post { tvRssi.text = "$rssi dBm" }
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (characteristic.uuid != txUuid) return
            val msg = String(characteristic.value ?: return, Charsets.UTF_8)
            handleMessage(msg)
        }
    }

    @SuppressLint("MissingPermission")
    private fun scheduleRssiRead() {
        if (!isConnected) return
        gatt?.readRemoteRssi()
        mainHandler.postDelayed({ scheduleRssiRead() }, 1000)
    }

    private fun handleMessage(msg: String) {
        mainHandler.post {
            val parts = msg.split("|")
            val alarmNow = msg.startsWith("ALARM:")
            tvAlarmState.text = if (alarmNow) "갇힘 경보 발동" else "안전 대기"
            tvAlarmState.setTextColor(Color.parseColor(if (alarmNow) "#EF4444" else "#22C55E"))
            alarmCard.background = cardBg(if (alarmNow) "#2A1215" else "#111827")

            var temp = "--"
            for (p in parts) {
                when {
                    p.startsWith("T:") -> { temp = p.drop(2); tvTemp.text = "${temp}°C" }
                    p.startsWith("H:") -> tvHum.text = "${p.drop(2)}%"
                    p.startsWith("S:") -> {
                        val s = p.drop(2).toIntOrNull() ?: 0
                        tvSuspicion.text = "${s}%"
                        progressSuspicion.progress = s.coerceIn(0, 100)
                    }
                    p.startsWith("D:") -> {
                        val d = p.drop(2).toIntOrNull() ?: 180
                        tvDoor.text = if (d <= 60) "열림" else "닫힘"
                    }
                    p.startsWith("C:") -> needCheck = (p.drop(2) == "1")
                    p.startsWith("K:") -> sensorOk = (p.drop(2) == "1")
                }
            }
            when {
                alarmNow -> {
                    tvAlarmState.text = "갇힘 경보 발동"
                    tvAlarmState.setTextColor(Color.parseColor("#EF4444"))
                    alarmCard.background = cardBg("#2A1215")
                }
                !sensorOk -> {
                    tvAlarmState.text = "센서 확인 필요"
                    tvAlarmState.setTextColor(Color.parseColor("#F59E0B"))
                    alarmCard.background = cardBg("#1F1A12")
                }
                needCheck -> {
                    tvAlarmState.text = "탑승자 확인 필요"
                    tvAlarmState.setTextColor(Color.parseColor("#F59E0B"))
                    alarmCard.background = cardBg("#1F1A12")
                }
                else -> {
                    tvAlarmState.text = "안전 대기"
                    tvAlarmState.setTextColor(Color.parseColor("#10B981"))
                    alarmCard.background = cardBg("#111827")
                }
            }
            btnCheckDone.visibility = if (needCheck) View.VISIBLE else View.GONE
            btnCheckDone.isEnabled = needCheck && isConnected
            btnCheckDone.alpha = if (needCheck && isConnected) 1.0f else 0.45f
            if (alarmNow && !lastAlarmNotified) {
                showAlarmNotification(temp)
            }
            lastAlarmNotified = alarmNow
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendCommand(cmd: String) {
        val g = gatt ?: return
        val c = rxChar ?: return
        c.value = (cmd + "\n").toByteArray(Charsets.UTF_8)
        g.writeCharacteristic(c)
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel("uniox_alarm", "UNIOX 경보", NotificationManager.IMPORTANCE_HIGH)
        nm.createNotificationChannel(ch)
    }

    @SuppressLint("MissingPermission")
    private fun showAlarmNotification(temp: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notif = android.app.Notification.Builder(this, "uniox_alarm")
            .setSmallIcon(android.R.mipmap.sym_def_app_icon)
            .setContentTitle("UNIOX 차량 갇힘 경보")
            .setContentText("통학버스 내부 움직임이 감지되었습니다. 차내 온도: ${temp}°C")
            .setAutoCancel(true)
            .build()
        nm.notify(1001, notif)
    }
}
