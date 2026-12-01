package com.example.rfantennaanalyzer

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.example.rfantennaanalyzer.data.AccessPoint
import com.example.rfantennaanalyzer.data.CsvExporter
import com.example.rfantennaanalyzer.data.MeasurementRecord
import com.example.rfantennaanalyzer.data.WifiReading
import com.example.rfantennaanalyzer.data.WifiRepository
import com.example.rfantennaanalyzer.domain.PatternAnalyzer
import com.example.rfantennaanalyzer.ui.Pattern3DView
import com.example.rfantennaanalyzer.ui.SignalBarView
import com.example.rfantennaanalyzer.ui.SignalHistoryView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : Activity() {
    companion object {
        private const val PERMISSION_REQUEST_CODE = 410
        private const val POLL_INTERVAL_MS = 200L
        private const val SIGNAL_RED = 0xFFEF4444.toInt()
        private const val SIGNAL_GREEN = 0xFF10B981.toInt()
        private const val ACCENT = 0xFF27D7B1.toInt()
        private const val SURFACE = 0xFF1A2833.toInt()
        private const val BACKGROUND = 0xFF101820.toInt()
        private const val TEXT_PRIMARY = 0xFFF3F7FA.toInt()
        private const val TEXT_MUTED = 0xFF9BAEBA.toInt()
    }

    private lateinit var repository: WifiRepository
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var pollingJob: Job? = null
    private var collectionJob: Job? = null
    private var receiverRegistered = false

    private lateinit var pages: List<ScrollView>
    private lateinit var tabButtons: List<Button>
    private lateinit var rssiText: TextView
    private lateinit var signalQualityText: TextView
    private lateinit var signalStateText: TextView
    private lateinit var signalBar: SignalBarView
    private lateinit var historyView: SignalHistoryView
    private lateinit var connectionInfoText: TextView
    private lateinit var targetInfoText: TextView
    private lateinit var scanList: LinearLayout
    private lateinit var scanStatusText: TextView
    private lateinit var thetaInput: EditText
    private lateinit var phiInput: EditText
    private lateinit var planeSpinner: Spinner
    private lateinit var stepSpinner: Spinner
    private lateinit var collectionStatusText: TextView
    private lateinit var registerPointButton: Button
    private lateinit var patternView: Pattern3DView
    private lateinit var metricsText: TextView
    private lateinit var patternStatusText: TextView

    private var latestReading: WifiReading? = null
    private var selectedTargetBssid: String? = null
    private val measurementRecords = mutableListOf<MeasurementRecord>()
    private var currentPatternGrid: com.example.rfantennaanalyzer.data.PatternGrid? = null
    private var isCollecting = false

    private val scanReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) {
                updateScanResults()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = WifiRepository(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildInterface()
        requestRequiredPermissions()
    }

    override fun onStart() {
        super.onStart()
        registerScanReceiver()
        repository.registerNetworkCallback()
        startPolling()
    }

    override fun onStop() {
        pollingJob?.cancel()
        pollingJob = null
        collectionJob?.cancel()
        collectionJob = null
        isCollecting = false
        if (::registerPointButton.isInitialized) registerPointButton.isEnabled = true
        repository.unregisterNetworkCallback()
        if (receiverRegistered) {
            try {
                unregisterReceiver(scanReceiver)
            } catch (_: IllegalArgumentException) {
                // Already unregistered.
            }
            receiverRegistered = false
        }
        super.onStop()
    }

    override fun onDestroy() {
        mainScope.cancel()
        super.onDestroy()
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BACKGROUND)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(15), dp(18), dp(10))
        }
        header.addView(text("RF Antenna Analyzer", 22f, TEXT_PRIMARY, true))
        header.addView(text("Wi-Fi RSSI • varredura • padrão de radiação", 12f, TEXT_MUTED))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(4), dp(12), dp(10))
        }
        val tabLabels = listOf("Sinal", "Scanner", "Diagrama 3D")
        val localTabs = tabLabels.mapIndexed { index, label ->
            makeButton(label, small = true).apply {
                setOnClickListener { showPage(index) }
                tabRow.addView(
                    this,
                    LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                        marginStart = dp(3)
                        marginEnd = dp(3)
                    }
                )
            }
        }
        tabButtons = localTabs
        root.addView(tabRow, LinearLayout.LayoutParams(-1, -2))

        val frame = FrameLayout(this)
        val signalPage = buildSignalPage()
        val scannerPage = buildScannerPage()
        val patternPage = buildPatternPage()
        pages = listOf(signalPage, scannerPage, patternPage)
        pages.forEachIndexed { index, page ->
            page.visibility = if (index == 0) View.VISIBLE else View.GONE
            frame.addView(page, FrameLayout.LayoutParams(-1, -1))
        }
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))

        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        setContentView(root)
        showPage(0)
    }

    private fun buildSignalPage(): ScrollView {
        val content = verticalContent()
        val card = makeCard()
        card.addView(text("Rede monitorada", 14f, TEXT_MUTED, true))
        rssiText = text("— dBm", 42f, TEXT_PRIMARY, true).apply {
            setPadding(0, dp(5), 0, 0)
        }
        card.addView(rssiText)
        signalStateText = text("Aguardando conexão Wi-Fi", 13f, TEXT_MUTED)
        card.addView(signalStateText)
        signalBar = SignalBarView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(34)).apply {
                topMargin = dp(13)
                bottomMargin = dp(9)
            }
        }
        card.addView(signalBar)
        signalQualityText = text("Qualidade: —", 14f, TEXT_PRIMARY, true)
        card.addView(signalQualityText)
        connectionInfoText = text("Frequência: —   Canal: —\nBSSID: —", 12f, TEXT_MUTED)
        connectionInfoText.setPadding(0, dp(7), 0, 0)
        card.addView(connectionInfoText)
        targetInfoText = text("Alvo: rede Wi-Fi conectada", 12f, TEXT_MUTED)
        targetInfoText.setPadding(0, dp(8), 0, 0)
        card.addView(targetInfoText)
        content.addView(card)

        val graphCard = makeCard()
        graphCard.addView(text("RSSI vs. tempo — últimos 30 segundos", 14f, TEXT_PRIMARY, true))
        historyView = SignalHistoryView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(205)).apply { topMargin = dp(8) }
        }
        graphCard.addView(historyView)
        content.addView(graphCard)

        val note = makeCard()
        note.addView(text("Leitura contínua", 14f, TEXT_PRIMARY, true))
        note.addView(
            text(
                "O app consulta a rede conectada em intervalos-alvo de 200 ms (5 Hz). A cadência real depende do agendamento do Android e do chipset; não é uma garantia de tempo real rígido.",
                12f,
                TEXT_MUTED
            )
        )
        note.addView(
            text(
                "Para medir outro AP, conecte o telefone à rede selecionada no Scanner. O Android não oferece RSSI contínuo de 200 ms para redes às quais o aparelho não está associado.",
                12f,
                TEXT_MUTED
            ).apply { setPadding(0, dp(8), 0, 0) }
        )
        content.addView(note)
        return wrapScroll(content)
    }

    private fun buildScannerPage(): ScrollView {
        val content = verticalContent()
        val controls = makeCard()
        controls.addView(text("Redes próximas", 16f, TEXT_PRIMARY, true))
        controls.addView(
            text(
                "A varredura é feita sob demanda. O Android pode limitar startScan(); os resultados exibidos também podem ser o cache da última varredura.",
                12f,
                TEXT_MUTED
            ).apply { setPadding(0, dp(5), 0, dp(10)) }
        )
        val scanButton = makeButton("Atualizar redes")
        scanButton.setOnClickListener {
            if (!repository.hasScanPermission()) {
                requestRequiredPermissions()
            } else {
                val accepted = repository.requestScan()
                scanStatusText.text = if (accepted) {
                    "Solicitação enviada; aguardando resultado do sistema…"
                } else {
                    "O sistema recusou ou limitou a varredura. Exibindo resultados disponíveis em cache."
                }
                updateScanResults()
            }
        }
        controls.addView(scanButton)
        scanStatusText = text("Nenhuma varredura solicitada.", 12f, TEXT_MUTED)
        scanStatusText.setPadding(0, dp(8), 0, 0)
        controls.addView(scanStatusText)
        controls.addView(
            text(
                "Aviso: para testes locais, a opção fica em Opções do desenvolvedor → Rede/Networking → Limitação de verificação de Wi-Fi. O app não altera essa configuração.",
                11f,
                0xFFFFD18A.toInt()
            ).apply { setPadding(0, dp(10), 0, 0) }
        )
        content.addView(controls)

        val listCard = makeCard()
        listCard.addView(text("Pontos de acesso encontrados", 14f, TEXT_PRIMARY, true))
        scanList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scanList.addView(text("Toque em uma rede para defini-la como alvo de medição.", 12f, TEXT_MUTED))
        listCard.addView(scanList)
        content.addView(listCard)

        val permissionButton = makeButton("Revisar permissões")
        permissionButton.setOnClickListener { requestRequiredPermissions() }
        content.addView(permissionButton)
        return wrapScroll(content)
    }

    private fun buildPatternPage(): ScrollView {
        val content = verticalContent()
        val setup = makeCard()
        setup.addView(text("Coleta angular", 16f, TEXT_PRIMARY, true))
        setup.addView(
            text(
                "Registre a média de 10 leituras (aprox. 2 s) em cada coordenada. Para os cortes principais, use Plano E com θ = 0° e varie φ; use Plano H com φ = 90° e varie θ.",
                12f,
                TEXT_MUTED
            ).apply { setPadding(0, dp(5), 0, dp(10)) }
        )

        planeSpinner = makeSpinner(listOf("Livre", "Plano E — θ = 0°", "Plano H — φ = 90°"))
        setup.addView(labeledControl("Plano de medição", planeSpinner))
        planeSpinner.setSelection(0)
        planeSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(
                parent: android.widget.AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                when (position) {
                    1 -> thetaInput.setText("0")
                    2 -> phiInput.setText("90")
                }
            }
        }

        thetaInput = makeNumberInput("0", "θ: azimute (0–360°)")
        phiInput = makeNumberInput("90", "φ: ângulo polar (0–180°)")
        setup.addView(labeledControl("Azimute θ (graus)", thetaInput))
        setup.addView(labeledControl("Elevação/polar φ (graus)", phiInput))
        setup.addView(text("Convenção usada: φ é o ângulo polar medido a partir do eixo +Z.", 11f, TEXT_MUTED))

        stepSpinner = makeSpinner(listOf("10°", "15°", "30°"))
        setup.addView(labeledControl("Passo angular", stepSpinner))
        val incrementRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val thetaStepButton = makeButton("θ + passo", small = true)
        thetaStepButton.setOnClickListener { incrementAngle(thetaInput, 360) }
        val phiStepButton = makeButton("φ + passo", small = true)
        phiStepButton.setOnClickListener { incrementAngle(phiInput, 180) }
        incrementRow.addView(thetaStepButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(5) })
        incrementRow.addView(phiStepButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginStart = dp(5) })
        setup.addView(incrementRow)

        registerPointButton = makeButton("Registrar ponto — 10 amostras")
        registerPointButton.setOnClickListener { registerMeasurementPoint() }
        setup.addView(registerPointButton)
        collectionStatusText = text("Nenhum ponto registrado nesta sessão.", 12f, TEXT_MUTED)
        collectionStatusText.setPadding(0, dp(8), 0, 0)
        setup.addView(collectionStatusText)
        content.addView(setup)

        val viewCard = makeCard()
        viewCard.addView(text("Superfície de radiação 3D", 15f, TEXT_PRIMARY, true))
        patternView = Pattern3DView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(325)).apply { topMargin = dp(8) }
        }
        viewCard.addView(patternView)
        viewCard.addView(
            text(
                "Arraste para girar X/Y; gire dois dedos para Z; pinça para zoom. A escala radial usa potência recebida normalizada.",
                11f,
                TEXT_MUTED
            )
        )
        val extrapolateButton = makeButton("Extrapolar para 3D por Revolução")
        extrapolateButton.setOnClickListener { extrapolatePattern() }
        viewCard.addView(extrapolateButton)
        patternStatusText = text("Registre pontos para gerar o diagrama.", 12f, TEXT_MUTED)
        patternStatusText.setPadding(0, dp(8), 0, 0)
        viewCard.addView(patternStatusText)
        content.addView(viewCard)

        val metricsCard = makeCard()
        metricsCard.addView(text("Análise automática", 15f, TEXT_PRIMARY, true))
        metricsText = text(
            "Direção de máximo: —\nRSSI de pico: —\nHPBW plano E: —\nHPBW plano H: —\nRelação frente-costas: —\nDiretividade estimada: —",
            13f,
            TEXT_MUTED
        ).apply { setPadding(0, dp(8), 0, dp(8)) }
        metricsCard.addView(metricsText)
        val exportButton = makeButton("Exportar / compartilhar CSV")
        exportButton.setOnClickListener { exportCsv() }
        metricsCard.addView(exportButton)
        content.addView(metricsCard)

        val caveat = makeCard()
        caveat.addView(text("Nota experimental", 13f, TEXT_PRIMARY, true))
        caveat.addView(
            text(
                "O RSSI é potência recebida pela cadeia Wi‑Fi, não uma medida calibrada do ganho da antena. Para comparar ângulos, mantenha fixos distância, AP, canal, largura de banda, orientação/polarização, potência de transmissão e ambiente; faça várias rotações e repetições. HPBW, F/B e diretividade são estimativas do padrão amostrado/extrapolado, não certificação de antena.",
                11f,
                TEXT_MUTED
            )
        )
        content.addView(caveat)
        return wrapScroll(content)
    }

    private fun requestRequiredPermissions() {
        val wanted = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        val missing = wanted.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), PERMISSION_REQUEST_CODE)
        } else {
            repository.registerNetworkCallback()
            startPolling()
            updateScanResults()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_CODE) {
            val fineGranted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            repository.registerNetworkCallback()
            startPolling()
            if (fineGranted) {
                updateScanResults()
            } else {
                Toast.makeText(
                    this,
                    "Permissão de localização precisa é necessária para ler resultados de varredura Wi-Fi no Android 10–15.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun registerScanReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(scanReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(scanReceiver, filter)
            }
            receiverRegistered = true
        } catch (_: RuntimeException) {
            receiverRegistered = false
        }
    }

    private fun startPolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = mainScope.launch {
            while (isActive) {
                val start = android.os.SystemClock.elapsedRealtime()
                updateLiveReading()
                val spent = android.os.SystemClock.elapsedRealtime() - start
                delay((POLL_INTERVAL_MS - spent).coerceAtLeast(1L))
            }
        }
    }

    private fun updateLiveReading() {
        val reading = repository.readConnectedNetwork()
        latestReading = reading
        if (reading == null) {
            rssiText.text = "— dBm"
            signalStateText.text = "Conecte-se a uma rede Wi-Fi para iniciar a leitura."
            signalQualityText.text = "Qualidade: —"
            connectionInfoText.text = "Frequência: —   Canal: —\nBSSID: —"
            return
        }

        rssiText.text = "${reading.rssiDbm} dBm"
        signalQualityText.text = "Qualidade equivalente: ${reading.qualityPercent}%"
        connectionInfoText.text = buildString {
            append("${reading.bandLabel} (${reading.frequencyMhz} MHz)   Canal: ")
            append(if (reading.channel > 0) reading.channel else "—")
            append("\nBSSID: ${reading.bssid}")
        }
        signalBar.setRssi(reading.rssiDbm)
        historyView.addSample(reading.timestampMs, reading.rssiDbm)

        val target = selectedTargetBssid
        if (target == null || target.equals(reading.bssid, ignoreCase = true)) {
            signalStateText.text = "${reading.ssid} • ${signalDescription(reading.rssiDbm)}"
            signalStateText.setTextColor(
                when {
                    reading.rssiDbm <= -80 -> SIGNAL_RED
                    reading.rssiDbm <= -70 -> 0xFFF59E0B.toInt()
                    else -> SIGNAL_GREEN
                }
            )
            targetInfoText.text = "Alvo: ${reading.ssid} (${reading.bssid})"
        } else {
            signalStateText.text = "Conectado a ${reading.ssid}, mas o alvo selecionado é outro AP."
            signalStateText.setTextColor(0xFFFFD18A.toInt())
            targetInfoText.text = "Alvo selecionado: $target — conecte-se a esse BSSID para medir."
        }
    }

    private fun readTargetReading(): WifiReading? {
        val reading = repository.readConnectedNetwork() ?: return null
        val target = selectedTargetBssid
        if (target != null && !target.equals(reading.bssid, ignoreCase = true)) return null
        return reading
    }

    private fun signalDescription(rssi: Int): String = when {
        rssi <= -80 -> "Crítico / muito fraco"
        rssi <= -70 -> "Fraco"
        rssi <= -60 -> "Moderado"
        rssi <= -50 -> "Bom"
        else -> "Excelente"
    }

    private fun updateScanResults() {
        if (!::scanList.isInitialized) return
        val accessPoints = repository.getScanResults()
        scanList.removeAllViews()
        if (accessPoints.isEmpty()) {
            scanList.addView(text("Nenhuma rede disponível. Verifique permissões, Wi-Fi e serviço de localização do Android.", 12f, TEXT_MUTED))
            return
        }
        accessPoints.forEach { accessPoint ->
            scanList.addView(createAccessPointRow(accessPoint))
        }
        scanStatusText.text = "${accessPoints.size} rede(s) na lista de resultados disponíveis."
    }

    private fun createAccessPointRow(accessPoint: AccessPoint): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = rounded(if (selectedTargetBssid.equals(accessPoint.bssid, true)) 0xFF214A48.toInt() else SURFACE, 10)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                selectedTargetBssid = accessPoint.bssid
                targetInfoText.text = "Alvo selecionado: ${accessPoint.ssid} (${accessPoint.bssid})"
                updateScanResults()
                updateLiveReading()
                Toast.makeText(this@MainActivity, "Alvo definido. Conecte o telefone a esse AP para medir em 5 Hz.", Toast.LENGTH_LONG).show()
            }
        }
        row.addView(text(accessPoint.ssid, 14f, TEXT_PRIMARY, true))
        row.addView(
            text(
                "${accessPoint.levelDbm} dBm  •  ${accessPoint.bandLabel}  •  canal ${if (accessPoint.channel > 0) accessPoint.channel else "—"}\n${accessPoint.bssid}  ${accessPoint.capabilities}",
                11f,
                TEXT_MUTED
            )
        )
        val params = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
        return row.also { it.layoutParams = params }
    }

    private fun registerMeasurementPoint() {
        if (isCollecting) return
        val theta = thetaInput.text.toString().toIntOrNull()
        val phi = phiInput.text.toString().toIntOrNull()
        if (theta == null || theta !in 0..360 || phi == null || phi !in 0..180) {
            Toast.makeText(this, "Informe θ entre 0–360° e φ entre 0–180°.", Toast.LENGTH_SHORT).show()
            return
        }
        val normalizedTheta = if (theta == 360) 0 else theta
        isCollecting = true
        registerPointButton.isEnabled = false
        val samples = mutableListOf<WifiReading>()
        val currentScope = mainScope
        collectionJob = currentScope.launch {
            repeat(10) { index ->
                readTargetReading()?.let { samples.add(it) }
                collectionStatusText.text = "Amostra ${index + 1}/10 • ${samples.size} válida(s)"
                delay(POLL_INTERVAL_MS)
            }
            if (samples.isNotEmpty()) {
                samples.forEach { reading ->
                    measurementRecords.add(
                        MeasurementRecord(
                            timestampMs = reading.timestampMs,
                            thetaDeg = normalizedTheta,
                            phiDeg = phi,
                            ssid = reading.ssid,
                            bssid = reading.bssid,
                            frequencyMhz = reading.frequencyMhz,
                            rssiDbm = reading.rssiDbm
                        )
                    )
                }
                val average = samples.map { it.rssiDbm }.average()
                val min = samples.minOf { it.rssiDbm }
                val max = samples.maxOf { it.rssiDbm }
                collectionStatusText.text = String.format(
                    Locale.getDefault(),
                    "Ponto (θ=%d°, φ=%d°): média %.1f dBm • faixa %d a %d dBm • %d/10 válidas. Total: %d leituras.",
                    normalizedTheta,
                    phi,
                    average,
                    min,
                    max,
                    samples.size,
                    measurementRecords.size
                )
                currentPatternGrid = null
                patternStatusText.text = "Dados atualizados. Gere novamente a malha 3D para recalcular a superfície."
                updatePatternMetrics()
            } else {
                collectionStatusText.text = "Nenhuma amostra válida. Verifique a conexão e se o BSSID alvo está conectado."
            }
            isCollecting = false
            registerPointButton.isEnabled = true
        }
    }

    private fun extrapolatePattern() {
        if (measurementRecords.isEmpty()) {
            Toast.makeText(this, "Registre pelo menos um ponto antes da extrapolação.", Toast.LENGTH_SHORT).show()
            return
        }
        val analyzer = PatternAnalyzer(measurementRecords.toList())
        currentPatternGrid = analyzer.extrapolateByRevolution()
        patternView.setPattern(currentPatternGrid!!)
        patternStatusText.text =
            "Malha 3D gerada por extrapolação. A hipótese de revolução/combinação dos cortes é uma aproximação axisimétrica, não uma medição esférica completa."
        updatePatternMetrics()
    }

    private fun updatePatternMetrics() {
        if (!::metricsText.isInitialized) return
        if (measurementRecords.isEmpty()) {
            metricsText.text = "Direção de máximo: —\nRSSI de pico: —\nHPBW plano E: —\nHPBW plano H: —\nRelação frente-costas: —\nDiretividade estimada: —"
            return
        }
        val metrics = PatternAnalyzer(measurementRecords.toList()).metrics(currentPatternGrid)
        fun degrees(value: Double?): String = value?.let { String.format(Locale.getDefault(), "%.0f°", it) } ?: "insuficiente"
        fun db(value: Double?): String = value?.let { String.format(Locale.getDefault(), "%.1f dB", it) } ?: "insuficiente"
        metricsText.text = buildString {
            append("Direção de máxima radiação: ")
            append(if (metrics.thetaMax != null && metrics.phiMax != null) {
                "θ=${degrees(metrics.thetaMax)}, φ=${degrees(metrics.phiMax)}"
            } else "insuficiente")
            append("\nRSSI de pico: ")
            append(metrics.peakRssi?.let { String.format(Locale.getDefault(), "%.1f dBm", it) } ?: "—")
            append("\nHPBW plano E (−3 dB): ${degrees(metrics.hpbwE)}")
            append("\nHPBW plano H (−3 dB): ${degrees(metrics.hpbwH)}")
            append("\nRelação frente-costas: ${db(metrics.frontToBackDb)}")
            append("\nDiretividade estimada: ")
            append(metrics.directivityDbi?.let { String.format(Locale.getDefault(), "%.2f dBi", it) } ?: "gere a malha 3D")
        }
    }

    private fun exportCsv() {
        if (measurementRecords.isEmpty()) {
            Toast.makeText(this, "Ainda não há leituras para exportar.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val file = CsvExporter.createCsv(this, measurementRecords.toList())
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_SUBJECT, "RF Antenna Analyzer — leituras RSSI")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Exportar dados CSV"))
        } catch (exception: Exception) {
            Toast.makeText(this, "Falha ao exportar CSV: ${exception.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun incrementAngle(input: EditText, maxValue: Int) {
        val step = stepSpinner.selectedItem?.toString()?.removeSuffix("°")?.toIntOrNull() ?: 10
        val current = input.text.toString().toIntOrNull() ?: 0
        val next = current + step
        input.setText(if (maxValue == 360) (next % 360).toString() else next.coerceAtMost(maxValue).toString())
    }

    private fun showPage(index: Int) {
        pages.forEachIndexed { pageIndex, page ->
            page.visibility = if (pageIndex == index) View.VISIBLE else View.GONE
        }
        tabButtons.forEachIndexed { tabIndex, button ->
            button.background = rounded(if (tabIndex == index) 0xFF205B56.toInt() else SURFACE, 12)
            button.setTextColor(if (tabIndex == index) Color.WHITE else TEXT_MUTED)
        }
        if (index == 1) updateScanResults()
    }

    private fun verticalContent(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(4), dp(14), dp(20))
    }

    private fun wrapScroll(content: View): ScrollView = ScrollView(this).apply {
        isFillViewport = true
        clipToPadding = false
        addView(content, FrameLayout.LayoutParams(-1, -2))
    }

    private fun makeCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = rounded(SURFACE, 16)
        val params = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        layoutParams = params
    }

    private fun text(value: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            textSize = sizeSp
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun makeButton(label: String, small: Boolean = false): Button = Button(this).apply {
        text = label
        textSize = if (small) 11f else 13f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = rounded(0xFF176F68.toInt(), 12)
        minHeight = dp(if (small) 38 else 46)
        minimumHeight = minHeight
        setPadding(dp(10), dp(4), dp(10), dp(4))
    }

    private fun makeSpinner(options: List<String>): Spinner = Spinner(this).apply {
        adapter = ArrayAdapter(
            this@MainActivity,
            android.R.layout.simple_spinner_dropdown_item,
            options
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        background = rounded(0xFF263945.toInt(), 8)
        setPadding(dp(8), 0, dp(8), 0)
    }

    private fun makeNumberInput(value: String, hint: String): EditText = EditText(this).apply {
        setText(value)
        this.hint = hint
        setHintTextColor(TEXT_MUTED)
        setTextColor(TEXT_PRIMARY)
        textSize = 14f
        inputType = android.text.InputType.TYPE_CLASS_NUMBER
        setSingleLine(true)
        background = rounded(0xFF263945.toInt(), 8)
        setPadding(dp(10), dp(6), dp(10), dp(6))
    }

    private fun labeledControl(label: String, control: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(text(label, 12f, TEXT_MUTED, true))
        addView(control, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(4) })
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) }
    }

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
