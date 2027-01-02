package com.nguiraze.net

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telephony.SmsManager
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Base64
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import android.speech.tts.TextToSpeech
import android.widget.RadioGroup
import android.widget.RadioButton
import android.speech.tts.UtteranceProgressListener
import android.widget.SeekBar
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.telephony.SubscriptionInfo
import android.app.AlertDialog
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

// ============================================================
// 1. MODELOS
// ============================================================

data class PedidoFila(
    val id: String,
    val numeroCliente: String,
    val megas: Int,
    val hora: String,
    val origemRemota: String? = null,
    val nomeCliente: String = ""
)

data class TransacaoConcluida(
    val numeroCliente: String,
    val megas: Int,
    val valorMT: Int,
    val hora: String,
    val simInfo: String,
    val status: String,
    val data: String = "",
    val agenteId: String = "",
    val pedidoId: String = "",
    val deviceId: String = "",
    val saldoAntes: Int = -1,
    val respostaOperadora: String = ""
)

data class AgenteExecutor(
    val id: Int,
    val nome: String,
    val sigla: String,
    var online: Boolean,
    var vendas: Int,
    var simTag: String
)

// ============================================================
// 2. ACTIVITY PRINCIPAL.
// ============================================================

class MainActivity : Activity() {

 // -------------------- CORES --------------------

private var bgTop = Color.rgb(5, 9, 16)
private var bgBot = Color.rgb(5, 9, 16)
private var cardNavy = Color.rgb(14, 20, 30)
private var cardDark = Color.rgb(12, 18, 27)
private var borderBlue = Color.rgb(29, 40, 55)

private var cyan = Color.rgb(65, 133, 245)
private var green = Color.rgb(48, 198, 128)
private var greenBg = Color.rgb(13, 49, 39)
private var yellow = Color.rgb(244, 185, 55)
private var red = Color.rgb(235, 70, 75)

private var white = Color.WHITE
private var lightBlue = Color.rgb(151, 161, 177)

private fun carregarTema() {
    val prefs = getSharedPreferences(
        "nguiraze_net_dados",
        Context.MODE_PRIVATE
    )

    when (prefs.getString("tema_aplicativo", "PADRAO")) {

        "PADRAO" -> {
            // Mantém exatamente as tuas cores atuais.
        }

        "VODACOM" -> {
            bgTop = Color.rgb(12, 12, 16)
            bgBot = Color.rgb(12, 12, 16)
            cardNavy = Color.rgb(28, 20, 24)
            cardDark = Color.rgb(22, 16, 20)
            borderBlue = Color.rgb(90, 35, 42)
            cyan = Color.rgb(235, 30, 45)
            green = Color.rgb(48, 198, 128)
            greenBg = Color.rgb(13, 49, 39)
            yellow = Color.rgb(244, 185, 55)
            red = Color.rgb(235, 40, 45)
            white = Color.WHITE
            lightBlue = Color.rgb(190, 180, 185)
        }

        "MPESA" -> {
            bgTop = Color.rgb(5, 20, 13)
            bgBot = bgTop
            cardNavy = Color.rgb(13, 38, 27)
            cardDark = Color.rgb(10, 30, 21)
            borderBlue = Color.rgb(30, 85, 55)
            cyan = Color.rgb(20, 185, 105)
            green = Color.rgb(48, 210, 120)
            greenBg = Color.rgb(13, 60, 35)
            yellow = Color.rgb(244, 185, 55)
            red = Color.rgb(235, 70, 75)
            white = Color.WHITE
            lightBlue = Color.rgb(155, 190, 170)
        }

        "CLASSICO" -> {
            bgTop = Color.rgb(15, 12, 28)
            bgBot = bgTop
            cardNavy = Color.rgb(29, 23, 48)
            cardDark = Color.rgb(22, 18, 38)
            borderBlue = Color.rgb(65, 48, 95)
            cyan = Color.rgb(145, 90, 235)
            green = Color.rgb(48, 198, 128)
            greenBg = Color.rgb(13, 49, 39)
            yellow = Color.rgb(244, 185, 55)
            red = Color.rgb(235, 70, 75)
            white = Color.WHITE
            lightBlue = Color.rgb(180, 170, 205)
        }

        "PRETO" -> {
            bgTop = Color.BLACK
            bgBot = Color.BLACK
            cardNavy = Color.rgb(15, 15, 15)
            cardDark = Color.rgb(8, 8, 8)
            borderBlue = Color.rgb(55, 55, 55)
            cyan = Color.WHITE
            green = Color.rgb(48, 198, 128)
            greenBg = Color.rgb(20, 45, 30)
            yellow = Color.rgb(244, 185, 55)
            red = Color.rgb(235, 70, 75)
            white = Color.WHITE
            lightBlue = Color.LTGRAY
        }

        "OCEANO" -> {
            bgTop = Color.rgb(5, 17, 27)
            bgBot = bgTop
            cardNavy = Color.rgb(12, 35, 48)
            cardDark = Color.rgb(8, 27, 38)
            borderBlue = Color.rgb(25, 75, 90)
            cyan = Color.rgb(0, 170, 190)
            green = Color.rgb(48, 198, 128)
            greenBg = Color.rgb(13, 49, 39)
            yellow = Color.rgb(244, 185, 55)
            red = Color.rgb(235, 70, 75)
            white = Color.WHITE
            lightBlue = Color.rgb(155, 185, 195)
        }

        "VERMELHO_BRANCO" -> {
            bgTop = Color.WHITE
            bgBot = Color.WHITE
            cardNavy = Color.rgb(245, 245, 245)
            cardDark = Color.rgb(235, 235, 235)
            borderBlue = Color.rgb(215, 215, 215)
            cyan = Color.rgb(220, 20, 35)
            green = Color.rgb(20, 155, 85)
            greenBg = Color.rgb(215, 245, 225)
            yellow = Color.rgb(190, 135, 15)
            red = Color.rgb(210, 25, 35)
            white = Color.rgb(25, 25, 25)
            lightBlue = Color.rgb(90, 90, 90)
        }

        "BRANCO" -> {
            bgTop = Color.WHITE
            bgBot = Color.WHITE
            cardNavy = Color.rgb(245, 245, 245)
            cardDark = Color.rgb(235, 235, 235)
            borderBlue = Color.rgb(210, 210, 210)
            cyan = Color.rgb(35, 100, 190)
            green = Color.rgb(20, 155, 85)
            greenBg = Color.rgb(215, 245, 225)
            yellow = Color.rgb(190, 135, 15)
            red = Color.rgb(210, 25, 35)
            white = Color.rgb(25, 25, 25)
            lightBlue = Color.rgb(90, 90, 90)
        }

        "OURO" -> {
            bgTop = Color.rgb(12, 11, 8)
            bgBot = bgTop
            cardNavy = Color.rgb(30, 26, 17)
            cardDark = Color.rgb(22, 19, 13)
            borderBlue = Color.rgb(100, 78, 35)
            cyan = Color.rgb(205, 170, 75)
            green = Color.rgb(48, 198, 128)
            greenBg = Color.rgb(13, 49, 39)
            yellow = Color.rgb(220, 180, 75)
            red = Color.rgb(235, 70, 75)
            white = Color.WHITE
            lightBlue = Color.rgb(190, 175, 140)
        }
    }
}

// ============================================================
// IDENTIFICAR OPERADORA DE CADA SIM
// ============================================================


private fun obterOperadoraSim(slotSim: Int): String {
    if (
        ActivityCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_PHONE_STATE
        ) != PackageManager.PERMISSION_GRANTED
    ) {
        return "DESCONHECIDA"
    }

    return try {
        val subscriptionManager =
            getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE)
                    as SubscriptionManager

        val assinaturas =
            subscriptionManager.activeSubscriptionInfoList ?: return "DESCONHECIDA"

        val info = assinaturas.firstOrNull {
            it.simSlotIndex == slotSim - 1
        } ?: return "DESCONHECIDA"

        val operadora = info.carrierName?.toString()
            ?.uppercase(Locale.ROOT)
            ?: ""

        when {
            operadora.contains("VODACOM") -> "VODACOM"
            operadora.contains("MOVITEL") -> "MOVITEL"
            else -> "DESCONHECIDA"
        }
    } catch (e: Exception) {
        Log.e("NGUIRAZE_SIM", "Erro ao identificar operadora", e)
        "DESCONHECIDA"
    }
}

    // -------------------- ELEMENTOS PRINCIPAIS --------------------

    private lateinit var content: LinearLayout
    private lateinit var navBar: LinearLayout
    private var abaAtual = "Início"
    private var tabelaExpandida = false

    private var tabelaCategoriaAtual = "Diário"
    private var tabelaCustosAbertos = false

    



    // -------------------- DADOS DA APLICAÇÃO --------------------

    private val concluidos = mutableListOf<TransacaoConcluida>()
    private val filaEspera = mutableListOf<PedidoFila>()
    private val executores = mutableListOf<AgenteExecutor>()

    private var pedidoEmCurso: PedidoFila? = null

    private fun guardarFila() {
        val json = JSONArray()

        filaEspera.forEach { pedido ->
            val item = JSONObject().apply {
                put("id", pedido.id)
                put("numero", pedido.numeroCliente)
                put("megas", pedido.megas)
                put("hora", pedido.hora)
                put("origemRemota", pedido.origemRemota ?: "")
                put("nomeCliente", pedido.nomeCliente)
            }
            json.put(item)
        }

        preferencias.edit()
            .putString("fila_pedidos", json.toString())
            .apply()
    }

    private fun carregarFila() {
        filaEspera.clear()

        val bruto = preferencias.getString("fila_pedidos", "") ?: ""
        if (bruto.isBlank()) return

        try {
            val json = JSONArray(bruto)

            for (i in 0 until json.length()) {
                val item = json.getJSONObject(i)

                filaEspera.add(
                    PedidoFila(
                        id = item.optString("id"),
                        numeroCliente = item.optString("numero"),
                        megas = item.optInt("megas"),
                        hora = item.optString("hora"),
                        origemRemota = item.optString("origemRemota").ifBlank { null },
                        nomeCliente = item.optString("nomeCliente", "")
                    )
                )
            }
        } catch (e: Exception) {
            Log.e("NGUIRAZE_FILA", "Erro ao carregar fila", e)
        }
    }

    // ============================================================
    // PEDIDO EM EXECUÇÃO - PERSISTÊNCIA
    // ============================================================

    private fun guardarPedidoEmCurso() {
        val pedido = pedidoEmCurso

        if (pedido == null) {
            preferencias.edit()
                .remove("pedido_em_curso")
                .apply()
            return
        }

        val json = JSONObject().apply {
            put("id", pedido.id)
            put("numero", pedido.numeroCliente)
            put("megas", pedido.megas)
            put("hora", pedido.hora)
            put("origemRemota", pedido.origemRemota ?: "")
        }

        preferencias.edit()
            .putString("pedido_em_curso", json.toString())
            .apply()
    }

    private fun carregarPedidoEmCurso() {
        val bruto = preferencias.getString("pedido_em_curso", "") ?: ""

        if (bruto.isBlank()) {
            pedidoEmCurso = null
            return
        }

        try {
            val json = JSONObject(bruto)

            pedidoEmCurso = PedidoFila(
                id = json.optString("id"),
                numeroCliente = json.optString("numero"),
                megas = json.optInt("megas"),
                hora = json.optString("hora"),
                origemRemota = json.optString("origemRemota").ifBlank { null }
            )
        } catch (e: Exception) {
            Log.e("NGUIRAZE_FILA", "Erro ao recuperar pedido ativo", e)
            pedidoEmCurso = null
        }
    }

    private fun sincronizarEstadoCompleto() {
        verificarNovoDia()
        carregarContadores()
        carregarPedidoEmCurso()
        carregarFila()
        carregarHistoricoTransferencias()
        sincronizarExecutoresComEstado()
    }

    private fun obterSimVisivelNaUi(): Int {
        if (preferencias.getBoolean("modo_sim_manual", false)) {
            return preferencias.getInt("sim_manual", 1).coerceIn(1, 2)
        }
        val limite = preferencias.getInt("limite_diario_sim", 10).coerceIn(1, 100)
        return if (sim1Usados < limite) 1 else 2
    }

    private fun definirSimManualNaUi(slot: Int) {
        val escolhido = slot.coerceIn(1, 2)

        val intent = Intent(this, FilaExecutorService::class.java).apply {
            action = FilaExecutorService.ACTION_DEFINIR_SIM_MANUAL
            putExtra(FilaExecutorService.EXTRA_SIM, escolhido)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    // -------------------- CONTROLO DOS SIMs --------------------

    private var simSelecionado: Int
        get() = preferencias.getInt("sim_selecionado", 1).coerceIn(1, 2)
        set(valor) {
            preferencias.edit()
                .putInt("sim_selecionado", valor.coerceIn(1, 2))
                .apply()
        }

    private var sim1Usados = 0
    private var sim2Usados = 0

    private var limiteDiarioSim: Int
        get() = preferencias.getInt("limite_diario_sim", 10).coerceIn(1, 100)
        set(valor) {
            preferencias.edit()
                .putInt("limite_diario_sim", valor.coerceIn(1, 100))
                .apply()
        }

    private var filtroConclusao = "Todos"
    private var filaPausada: Boolean
        get() = preferencias.getBoolean("fila_pausada", false)
        set(valor) {
            preferencias.edit()
                .putBoolean("fila_pausada", valor)
                .apply()
        }

    private var metaGb: Int
        get() = preferencias.getInt("meta_gb", 10)
        set(valor) {
            preferencias.edit()
                .putInt("meta_gb", valor.coerceAtLeast(1))
                .apply()
        }

    private var custoPorGb: Double
        get() = preferencias.getFloat("custo_por_gb", 15f).toDouble()
        set(valor) {
            preferencias.edit()
                .putFloat("custo_por_gb", valor.coerceAtLeast(0.0).toFloat())
                .apply()
        }

    private val preferencias by lazy {
        getSharedPreferences("nguiraze_net_dados", Context.MODE_PRIVATE)
    }

    private val prefsSmsSync by lazy {
        getSharedPreferences("nguiraze_sms_sync", Context.MODE_PRIVATE)
    }

    private var executorLocalAtivo: Boolean
        get() = preferencias.getBoolean("executor_local_ativo", true)
        set(valor) {
            preferencias.edit()
                .putBoolean("executor_local_ativo", valor)
                .apply()
        }

    private val ussdDebugPrefs by lazy {
        getSharedPreferences("ussd_debug", Context.MODE_PRIVATE)
    }

    private val ussdPedidoPrefs by lazy {
        getSharedPreferences("ussd_pedido_ativo", Context.MODE_PRIVATE)
    }

        private val eventosReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                "com.nguiraze.net.NOVO_PEDIDO_SMS" -> {
                    Log.i("NGUIRAZE_FILA", "Novo pedido SMS recebido.")
                    consumirNgsyncPendentes()
                    sincronizarEstadoCompleto()
                    processarProximaFilaSePossivel()
                }
                "com.nguiraze.net.USSD_TERMINADO",
                FilaExecutorService.ACTION_ESTADO_ATUALIZADO -> {
                    sincronizarEstadoCompleto()
                }
            }

            if (::content.isInitialized && abaAtual != "Config") {
                navegarPara(abaAtual)
            }
        }
    }

    // ============================================================
    // 3. INICIALIZAÇÃO
    // ============================================================
    override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

        if (!LicenseManager.isLicenseActive(this)) {
    startActivity(android.content.Intent(this, LicenseActivity::class.java))
    finish()
    return
}
        carregarTema()

        val permissoesSms = if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.SEND_SMS,
                Manifest.permission.POST_NOTIFICATIONS
            )
        } else {
            arrayOf(
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.SEND_SMS
            )
        }

        val permissoesEmFalta = permissoesSms.filter { permissao ->
            ActivityCompat.checkSelfPermission(
                this,
                permissao
            ) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()

        if (permissoesEmFalta.isNotEmpty()) {
            ActivityCompat.requestPermissions(
                this,
                permissoesEmFalta,
                1001
            )
        }

        inicializarExecutores()
        sincronizarEstadoCompleto()

        window.statusBarColor = bgTop
        window.navigationBarColor = bgBot

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgTop)
        }

        val scroll = ScrollView(this).apply {
            clipToPadding = false
            isFillViewport = true
        }

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), espacoTopoBarraStatus(), dp(14), dp(24))
        }

        scroll.addView(
            content,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(cardNavy)
            setPadding(dp(4), dp(6), dp(4), dp(22))
        }

        root.addView(
            navBar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(88)
            )
        )

        setContentView(root)

        val servicoFila = Intent(
            this,
            FilaExecutorService::class.java
        ).apply {
            action = FilaExecutorService.ACTION_INICIAR
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(servicoFila)
            } else {
                startService(servicoFila)
            }
        } catch (e: Exception) {
            Log.e("NGUIRAZE_FILA", "Erro ao iniciar serviço na criação", e)
        }

        consumirNgsyncPendentes()
        sincronizarEstadoCompleto()
        navegarPara("Início")
    }

    
     private fun carregarHistoricoTransferencias() {
    val dados = preferencias.getString(
        "historico_transferencias",
        ""
    ) ?: ""

    concluidos.clear()

    if (dados.isBlank()) return

    dados.lines().forEach { linha ->
        val partes = linha.split("|")

        if (partes.size >= 6) {
            val simInfo = partes[4]

            val agenteAntigo = when {
                simInfo.trim() == "SIM 1" -> "A1"
                simInfo.trim() == "SIM 2" -> "A2"
                else -> "REMOTO"
            }

            val formatoNovo = partes.size >= 9

            concluidos.add(
                TransacaoConcluida(
                    numeroCliente = partes[0],
                    megas = partes[1].toIntOrNull() ?: 0,
                    valorMT = partes[2].toIntOrNull() ?: 0,
                    hora = partes[3],
                    simInfo = simInfo,
                    status = partes[5],

                    data = when {
                        partes.size == 8 -> partes[6]
                        partes.size >= 10 -> partes[6]
                        else -> ""
                    },

                    pedidoId = when {
                        formatoNovo && partes.size == 9 -> partes[6]
                        partes.size >= 10 -> partes[7]
                        else -> ""
                    },

                    agenteId = when {
                        formatoNovo && partes.size == 9 -> partes[7]
                        partes.size >= 10 -> partes[8]
                        partes.size == 8 -> partes[7]
                        else -> agenteAntigo
                    },

                    deviceId = when {
                        formatoNovo && partes.size == 9 -> partes[8]
                        partes.size >= 10 -> partes[9]
                        else -> ""
                    },

                    saldoAntes = when {
                        partes.size >= 11 -> partes[10].toIntOrNull() ?: -1
                        else -> -1
                    }
                )
            )
        }
    }
}
    

    private fun guardarHistoricoTransferencias() {
        // Se a lista em memória ficou vazia, limpa de verdade no disco e no Firebase
        if (concluidos.isEmpty()) {
            HistoricoManager.limparTudo(this)
            return
        }

        concluidos.forEach { item ->
            HistoricoManager.guardar(
                context = this,
                numero = item.numeroCliente,
                megas = item.megas,
                valor = item.valorMT,
                hora = item.hora,
                simInfo = item.simInfo,
                status = item.status,
                pedidoId = item.pedidoId,
                agenteId = item.agenteId,
                deviceId = item.deviceId,
                data = item.data,
                saldoAntes = item.saldoAntes
            )
        }
    }

    private fun eliminarTodoHistoricoTransferencias() {
        concluidos.clear()
        HistoricoManager.limparTudo(this)
    }



    override fun onResume() {
        super.onResume()
        consumirNgsyncPendentes()
        sincronizarEstadoCompleto()
        processarProximaFilaSePossivel()
        if (::content.isInitialized) {
            navegarPara(abaAtual)
        }
    }

    override fun onStart() {
        super.onStart()

        val filtro = IntentFilter().apply {
            addAction("com.nguiraze.net.USSD_TERMINADO")
            addAction("com.nguiraze.net.NOVO_PEDIDO_SMS")
            addAction(FilaExecutorService.ACTION_ESTADO_ATUALIZADO)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(
                eventosReceiver,
                filtro,
                Context.RECEIVER_NOT_EXPORTED
            )
        } else {
            registerReceiver(eventosReceiver, filtro)
        }
    }

    override fun onStop() {
        try {
            unregisterReceiver(eventosReceiver)
        } catch (_: Exception) {
        }
        super.onStop()
    }

    // ============================================================
    // 4. EXECUTORES, NAVEGAÇÃO, USSD E SINCRONIZAÇÃO SMS
    // ============================================================

    private fun inicializarExecutores() {
        if (executores.isNotEmpty()) return

        val executor1Online = preferencias.getBoolean(
            "executor_1_online",
            executorLocalAtivo
        )

        val executor2Online = preferencias.getBoolean(
            "executor_2_online",
            true
        )

        executorLocalAtivo = executor1Online

        executores.addAll(
            listOf(
                AgenteExecutor(
                    1, "CENTRAL", "A1",
                    executor1Online, sim1Usados, "SIM 1"
                ),
                AgenteExecutor(
                    2, "Agente Local 2", "A2",
                    executor2Online, sim2Usados, "SIM 2"
                )
            )
        )
    }

    private fun sincronizarExecutoresComEstado() {
        val rotuloSim1 = "SIM 1"
        val rotuloSim2 = "SIM 2"

        if (executores.size >= 1) {
            executores[0].vendas = sim1Usados
            executores[0].simTag = rotuloSim1
            executores[0].online = preferencias.getBoolean("executor_1_online", executorLocalAtivo)
        }

        if (executores.size >= 2) {
            executores[1].vendas = sim2Usados
            executores[1].simTag = rotuloSim2
            executores[1].online = preferencias.getBoolean("executor_2_online", true)
        }
    }

    private fun obterNumeroSim(slot: Int): String {
        val chave = if (slot == 1) "sim1_numero" else "sim2_numero"
        return preferencias.getString(chave, "") ?: ""
    }

    private fun guardarNumeroSim(slot: Int, numero: String) {
        val chave = if (slot == 1) "sim1_numero" else "sim2_numero"
        preferencias.edit()
            .putString(chave, numero.trim())
            .apply()
    }

    private fun obterSaldoSim(slot: Int): String {
        val chave = if (slot == 1) "sim1_saldo" else "sim2_saldo"
        return preferencias.getString(chave, "") ?: ""
    }

    private fun guardarSaldoSim(slot: Int, saldo: String) {
        val chave = if (slot == 1) "sim1_saldo" else "sim2_saldo"
        preferencias.edit()
            .putString(chave, saldo.trim())
            .apply()
    }

    private fun abrirDialogoEditarTexto(
        tituloDialogo: String,
        dica: String,
        valorAtual: String,
        tipoEntrada: Int,
        onSalvar: (String) -> Unit
    ) {
        val campo = EditText(this).apply {
            setText(valorAtual)
            hint = dica
            setTextColor(white)
            setHintTextColor(lightBlue)
            textSize = 14f
            inputType = tipoEntrada
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundRect(bgTop, borderBlue, 10)
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(6))
            addView(campo)
        }

        android.app.AlertDialog.Builder(this)
            .setTitle(tituloDialogo)
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                onSalvar(campo.text.toString().trim())
            }
            .show()
    }

    private fun consumirNgsyncPendentes() {
        val bruto = preferencias.getString("ngsync_pendentes_sms", "") ?: ""
        if (bruto.isBlank()) return
        preferencias.edit().remove("ngsync_pendentes_sms").apply()

        bruto.lines().filter { it.isNotBlank() }.forEach { linha ->
            val idx = linha.indexOf("::")
            if (idx >= 0) {
                val rem = linha.substring(0, idx)
                val msg = linha.substring(idx + 2)
                processarSmsSync(msg, rem)
            }
        }
    }

    private fun navegarPara(aba: String) {
        abaAtual = aba
        sincronizarExecutoresComEstado()
        content.removeAllViews()

        when (aba) {
            "Início" -> telaInicio()
            "Meta" -> telaMeta()
            "Fila" -> telaFilaExecutores()
            "Concluídos" -> telaConcluidos()
            "SIMs" -> telaSims()
            "Conexão" -> telaConexoes()
            "Config" -> telaConfig()
            "Tabela" -> telaTabela()
            "Pagamentos" -> telaPagamentos()
            else -> telaInicio()
        }

        renderizarBarraInferior()
    }

    private fun normalizarNumeroMocambique(numero: String): String {
        val digitos = numero.filter { it.isDigit() }
        return if (digitos.length == 12 && digitos.startsWith("258")) {
            digitos.removePrefix("258")
        } else {
            digitos
        }
    }

    private fun jaProcessouSyncId(id: String): Boolean {
        if (id.isBlank()) return false
        val vistos = preferencias.getStringSet("sync_ids_vistos", emptySet()) ?: emptySet()
        return id in vistos
    }

    private fun marcarSyncIdVisto(id: String) {
        if (id.isBlank()) return
        val atual = (preferencias.getStringSet("sync_ids_vistos", emptySet()) ?: emptySet()).toMutableSet()
        if (atual.size > 300) {
            atual.clear()
        }
        atual.add(id)
        preferencias.edit().putStringSet("sync_ids_vistos", atual).apply()
    }

    private fun registarEventoSync(enviado: Boolean) {
        val chave = if (enviado) "sms_total_enviados" else "sms_total_recebidos"
        val novoTotal = prefsSmsSync.getInt(chave, 0) + 1
        prefsSmsSync.edit()
            .putInt(chave, novoTotal)
            .putLong("ultima_sync", System.currentTimeMillis())
            .putBoolean("erro_sync", false)
            .apply()
    }

    private fun enviarSmsSync(mensagem: String, destinoOverride: String = ""): Boolean {
        val bruto = destinoOverride.ifBlank {
            prefsSmsSync.getString("numero_outro_telemovel", "") ?: ""
        }
        val destino = normalizarNumeroMocambique(bruto)

        if (destino.length < 9) {
            prefsSmsSync.edit().putBoolean("erro_sync", true).apply()
            Toast.makeText(this, "Configura primeiro o número do outro telemóvel.", Toast.LENGTH_SHORT).show()
            return false
        }

        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            prefsSmsSync.edit().putBoolean("erro_sync", true).apply()
            requestPermissions(arrayOf(Manifest.permission.SEND_SMS), 102)
            return false
        }

        return try {
            val smsManager = getSystemService(SmsManager::class.java)
            smsManager.sendTextMessage(destino, null, mensagem, null, null)
            registarEventoSync(enviado = true)
            true
        } catch (e: Exception) {
            prefsSmsSync.edit().putBoolean("erro_sync", true).apply()
            Toast.makeText(this, "Falha ao enviar SMS sync: ${e.message}", Toast.LENGTH_SHORT).show()
            false
        }
    }
    

fun processarSmsSync(corpoSms: String, remetenteSms: String = "") {
    val receberAuto = prefsSmsSync.getBoolean("receber_dados_auto", true)
    if (!receberAuto) return

    val texto = corpoSms.trim()
    if (!texto.startsWith("NGSYNC|")) return

    val partes = texto.split("|")
    if (partes.size < 5) return

    val acao = partes[1].uppercase(Locale.ROOT)
    val id = partes[2].trim()

    if (id.isBlank()) return

    // Permite receber estados diferentes do mesmo pedido.
    val chaveSync = if (acao == "STATUS") {
        "$acao:$id:${partes.getOrNull(5)?.uppercase(Locale.ROOT) ?: ""}"
    } else {
        "$acao:$id"
    }

    if (jaProcessouSyncId(chaveSync)) return

    marcarSyncIdVisto(chaveSync)
    registarEventoSync(enviado = false)

    when (acao) {

        "SEND" -> {
            if (partes.size < 6) return

            val numero = normalizarNumeroMocambique(partes[3])
            val megas = partes[4].toIntOrNull() ?: 0
            val sim = partes[5].toIntOrNull()?.coerceIn(1, 2)
                ?: simSelecionado
            val nomeCliente = try {
    if (partes.size >= 8 && partes[7].isNotBlank()) {
        String(
            android.util.Base64.decode(
                partes[7],
                android.util.Base64.DEFAULT
            ),
            Charsets.UTF_8
        )
    } else {
        ""
    }
} catch (_: Exception) {
    ""
            }

            if (numero.length >= 9 && megas > 0) {
                sincronizarEstadoCompleto()

                val ultimoProcessado =
                    preferencias.getString("ultimo_pedido_processado_id", "") ?: ""

                val jaExiste = pedidoEmCurso?.id == id ||
                    filaEspera.any { it.id == id } ||
                    ultimoProcessado == id

                if (!jaExiste) {
                    val hora = SimpleDateFormat(
                        "HH:mm",
                        Locale.getDefault()
                    ).format(Date())

                    val pedido = PedidoFila(
                        id = id,
                        numeroCliente = numero,
                        megas = megas,
                        hora = hora,
                        origemRemota = normalizarNumeroMocambique(
                            remetenteSms
                        ).ifBlank { null },
                        nomeCliente = nomeCliente
                    )

                    simSelecionado = sim
                    guardarContadores()

                    filaEspera.add(pedido)
                    guardarFila()
                    processarProximaFilaSePossivel()
                }

                if (
                    ::content.isInitialized &&
                    (abaAtual == "Fila" || abaAtual == "Início")
                ) {
                    navegarPara(abaAtual)
                }
            }
        }

        "STATUS" -> {
            if (partes.size < 6) return

            val numero = normalizarNumeroMocambique(partes[3])
            val megas = partes[4].toIntOrNull() ?: 0
            val estado = partes[5].uppercase(Locale.ROOT)

            if (numero.length < 9 || megas <= 0) return

            val hora = SimpleDateFormat(
                "HH:mm",
                Locale.getDefault()
            ).format(Date())

            val dataAtual = SimpleDateFormat(
                "yyyy-MM-dd",
                Locale.getDefault()
            ).format(Date())

            val origemLimpa = normalizarNumeroMocambique(
                remetenteSms
            ).ifBlank { "REMOTO" }

            val statusRecebido = when (estado) {
                "CONCLUIDO", "ENTREGUE", "OK" -> "Entregue"
                "INCERTO" -> "Incerto"
                else -> "Falhou"
            }

            // Procura o pedido já existente pelo ID.
            val anterior = concluidos.firstOrNull {
                it.pedidoId == id
            }

            // Não permite que um estado posterior apague uma entrega confirmada.
            val statusFinal = if (
                anterior?.status.equals("Entregue", true) &&
                statusRecebido != "Entregue"
            ) {
                "Entregue"
            } else {
                statusRecebido
            }

            // Remove a versão antiga da lista para evitar duplicação.
            concluidos.removeAll {
                it.pedidoId == id
            }

            // Guarda novamente o mesmo pedido, mantendo o ID original.
            concluidos.add(
                0,
                TransacaoConcluida(
                    numeroCliente = numero,
                    megas = megas,
                    valorMT = calcularValorEstimadoMT(megas),
                    hora = hora,
                    simInfo = "Sync $origemLimpa",
                    status = statusFinal,
                    data = dataAtual,
                    agenteId = anterior?.agenteId
                        ?.takeIf { it.isNotBlank() } ?: "REMOTO",
                    pedidoId = id,
                    deviceId = anterior?.deviceId ?: "",
                    saldoAntes = anterior?.saldoAntes ?: -1
                )
            )

            // HistoricoManager atualiza o registo existente pelo pedidoId.
            guardarHistoricoTransferencias()

            if (
                ::content.isInitialized &&
                (abaAtual == "Concluídos" || abaAtual == "Início")
            ) {
                navegarPara(abaAtual)
            }
        }
    }
}


    private fun calcularValorEstimadoMT(megas: Int): Int {
        return when {
            megas <= 0 -> 0
            megas == 100 -> 10
            else -> ((megas / 100.0) * 10.0).toInt().coerceAtLeast(10)
        }
    }

    private fun despacharDoPagamento(numero: String, megas: Int) {
        val limpo = normalizarNumeroMocambique(numero)

        if (limpo.length < 9 || megas <= 0) {
            Toast.makeText(
                this,
                "Dados insuficientes para enviar megas.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val hora = SimpleDateFormat(
            "HH:mm",
            Locale.getDefault()
        ).format(Date())

        val novoPedido = PedidoFila(
            id = UUID.randomUUID().toString(),
            numeroCliente = limpo,
            megas = megas,
            hora = hora
        )

        carregarFila()
        filaEspera.add(novoPedido)
        guardarFila()

        Toast.makeText(
            this,
            "Pedido adicionado à fila: $limpo (${megas} MB).",
            Toast.LENGTH_SHORT
        ).show()

        processarProximaFilaSePossivel()
    }

    private fun processarProximaFilaSePossivel() {
        val servico = Intent(
            this,
            FilaExecutorService::class.java
        ).apply {
            action = FilaExecutorService.ACTION_PROCESSAR_FILA
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(servico)
            } else {
                startService(servico)
            }

            Log.i(
                "NGUIRAZE_FILA",
                "Pedido enviado ao serviço para processar a fila."
            )
        } catch (e: Exception) {
            Log.e(
                "NGUIRAZE_FILA",
                "Erro ao solicitar processamento da fila.",
                e
            )

            Toast.makeText(
                this,
                "Não foi possível iniciar o serviço da fila.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // ============================================================
    // 5. TELA INICIAL
    // ============================================================

    private fun telaInicio() {
        val entreguesHoje = concluidos.filter { it.status == "Entregue" }
        val totalConcluidas = entreguesHoje.size
        val totalMegas = entreguesHoje.sumOf { it.megas }
        val gbCalculados = totalMegas / 1024.0

        val progresso = if (metaGb > 0) {
            (gbCalculados / metaGb.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }

        val gbStr = String.format(Locale("pt", "MZ"), "%.2f", gbCalculados)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val avatar = txt("🤖", 19f, white).apply {
            gravity = Gravity.CENTER
            background = oval(Color.rgb(12, 42, 95), cyan)
        }

        header.addView(avatar, LinearLayout.LayoutParams(dp(42), dp(42)))

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)

            addView(txt("NGUIRAZE NET", 16f, cyan, true))
            addView(txt("Versão instalada: 1.86 (86)", 11f, lightBlue))
        }

        header.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f))

        val ussdLigado = acessibilidadeAtiva()
        header.addView(
            pillBadge(
                if (ussdLigado) "● USSD ligado" else "● USSD não ligado",
                if (ussdLigado) green else yellow,
                if (ussdLigado) greenBg else Color.rgb(55, 43, 12),
                if (ussdLigado) green else yellow
            ).apply {
                setOnClickListener { abrirDefinicoesAcessibilidade() }
            }
        )

        content.addView(header)

        val summaryCard = cardBox(cardNavy, borderBlue).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL

            addView(
                RingProgressView(
                    this@MainActivity,
                    progresso,
                    gbStr,
                    "GB VENDIDOS"
                ),
                LinearLayout.LayoutParams(dp(140), dp(140)).apply {
                    rightMargin = dp(6)
                }
            )

            val pedidosCircle = RingProgressView(
    this@MainActivity,
    1f,
    "$totalConcluidas",
    "ATENDIDOS"
)

          addView(
                pedidosCircle,
                LinearLayout.LayoutParams(dp(140), dp(140)).apply {
                    leftMargin = dp(140)
                }
            )
        }

        content.addView(summaryCard)

        val iconsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(6)
                bottomMargin = dp(16)
            }
        }
            val atalhos = listOf(
            Triple("➤", "Enviar megas", { abrirDialogOrdemEnvioManual() }),
            Triple("☰", "Fila", { navegarPara("Fila") }),
            Triple("▤", "Histórico", { navegarPara("Concluídos") }),
            Triple("◉", "Meta", { navegarPara("Meta") })

        )

        atalhos.forEach { item ->
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER

                val circle = txt(item.first, 17f, white, true).apply {
                    gravity = Gravity.CENTER
                    background = oval(
                        Color.rgb(14, 65, 165),
                        Color.rgb(45, 135, 255)
                    )
                }

                addView(circle, LinearLayout.LayoutParams(dp(52), dp(52)))
                addView(
                    txt(item.second, 11f, white, true).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, dp(5), 0, 0)
                    }
                )

                setOnClickListener { item.third() }
            }

            iconsRow.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        }

        content.addView(iconsRow)

        val simHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(8)
            }

            addView(
                txt("CARTÕES SIM", 13f, lightBlue, true),
                LinearLayout.LayoutParams(0, -2, 1f)
            )

            addView(
                pillBadge("+ Gerir SIMs", cyan, cardDark, cyan).apply {
                    setOnClickListener { navegarPara("SIMs") }
                }
            )
        }

        content.addView(simHeader)

        val simsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(6)
            }
        }

        fun miniSimBox(numero: Int, usados: Int): LinearLayout {
            val ativo = simSelecionado == numero

            return cardBox(
                if (ativo) Color.rgb(10, 38, 36) else cardDark,
                if (ativo) green else borderBlue
            ).apply {
                val top = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL

                    addView(
                        txt(
                            "SIM $numero",
                            12f,
                            if (ativo) green else lightBlue,
                            true
                        ),
                        LinearLayout.LayoutParams(0, -2, 1f)
                    )

                    if (ativo) addView(txt("●", 12f, green))
                }

                addView(top)
                addView(txt("$usados/$limiteDiarioSim", 22f, white, true))
                addView(
                    txt("transferências", 11f, lightBlue).apply {
                        setPadding(0, 0, 0, dp(8))
                    }
                )

                val btns = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                if (!ativo) {
                    btns.addView(
                        smallActionBtn("Usar", green) {
                            simSelecionado = numero
                            guardarContadores()

                            val intentManual = Intent(this@MainActivity, FilaExecutorService::class.java).apply {
                                action = FilaExecutorService.ACTION_DEFINIR_SIM_MANUAL
                                putExtra(FilaExecutorService.EXTRA_SIM, numero)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                startForegroundService(intentManual)
                            } else {
                                startService(intentManual)
                            }

                            navegarPara("Início")
                        },
                        LinearLayout.LayoutParams(0, dp(30), 1f).apply {
                            rightMargin = dp(4)
                        }
                    )
                }

                btns.addView(
                    smallActionBtn("Reset", yellow) {
                        if (numero == 1) sim1Usados = 0 else sim2Usados = 0
                        guardarContadores()
                        navegarPara("Início")
                    },
                    LinearLayout.LayoutParams(0, dp(30), 1f)
                )

                addView(btns)
            }
        }

        simsRow.addView(
            miniSimBox(1, sim1Usados),
            LinearLayout.LayoutParams(0, -2, 1f).apply {
                rightMargin = dp(6)
            }
        )

        simsRow.addView(
            miniSimBox(2, sim2Usados),
            LinearLayout.LayoutParams(0, -2, 1f).apply {
                leftMargin = dp(6)
            }
        )

        content.addView(simsRow)

        content.addView(
            txt("Contadores diários dos cartões SIM", 11f, lightBlue).apply {
                setPadding(0, 0, 0, dp(10))
            }
        )

        val filaBar = cardBox(cardDark, borderBlue).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL

            addView(
                txt("FILA DE ESPERA (${filaEspera.size})", 12f, lightBlue, true),
                LinearLayout.LayoutParams(0, -2, 1f)
            )

            addView(
                smallActionBtn(
                    if (filaPausada) "▶ Retomar" else "❚❚ Pausar",
                    yellow
                ) {
                    filaPausada = !filaPausada

                    if (!filaPausada) {
                        carregarFila()
                        processarProximaFilaSePossivel()
                    }

                    navegarPara("Início")
                },
                LinearLayout.LayoutParams(dp(95), dp(32))
            )
        }

        content.addView(filaBar)

        content.addView(
            txt("Últimos pedidos", 15f, white, true).apply {
                setPadding(0, dp(4), 0, dp(8))
            }
        )

        val ultimos = concluidos
            .filter { it.status == "Entregue" }
            .take(3)

        if (ultimos.isEmpty()) {
            content.addView(
                txt(
                    "Ainda não existem transferências confirmadas.",
                    12f,
                    lightBlue
                ).apply {
                    setPadding(0, dp(4), 0, dp(8))
                }
            )
        } else {
            ultimos.forEach { content.addView(buildTransacaoRow(it)) }
        }
    }


    // ============================================================
    // PÁGINA CONEXÕES — PAINEL PROFISSIONAL MULTI-TELEFONE (HOST | BOT | SMS)
    // ============================================================

    private fun telaConexoes() {
        content.removeAllViews()

        val cBgCard = android.graphics.Color.parseColor("#121722")
        val cBgInner = android.graphics.Color.parseColor("#0B0F17")
        val cBorder = android.graphics.Color.parseColor("#1E2636")
        val cSub = android.graphics.Color.parseColor("#8A94A6")
        val cGreenPill = android.graphics.Color.parseColor("#0F2E22")
        val cRedPill = android.graphics.Color.parseColor("#2E1218")
        val cBlueBadge = android.graphics.Color.parseColor("#0E2A47")
        val cPurpleBadge = android.graphics.Color.parseColor("#2B1645")
        val cIndigoBadge = android.graphics.Color.parseColor("#172554")
        val cOrangeBadge = android.graphics.Color.parseColor("#3B210B")

        val netPrefs = getSharedPreferences("nguiraze_net_dados", MODE_PRIVATE)
        var netAtiva = netPrefs.getBoolean("internet_sync_ativo", true)
        val isExecutorAtual = AgentClusterManager.isExecutor(this)
        val modoPainelSalvo = netPrefs.getString("modo_painel_conexoes", if (isExecutorAtual) "BOT" else "HOST") ?: "HOST"
        val meuDeviceId = AgentClusterManager.obterDeviceId(this)
        val urlFirebaseAtual = InternetSyncManager.obterBaseUrl(this)
        val totalNetEnviados = prefsSmsSync.getInt("net_total_enviados", 0)
        val totalSmsEnviados = prefsSmsSync.getInt("sms_total_enviados", 0)
        val totalSmsRecebidos = prefsSmsSync.getInt("sms_total_recebidos", 0)
        var formNovoAgenteAberto = netPrefs.getBoolean("form_novo_agente_aberto", false)
        val filtroRegisto = netPrefs.getString("filtro_registo_conexao", "Todos") ?: "Todos"

        val agentesCadastrados = AgentClusterManager.listarAgentes(this)
        val onlineCount = agentesCadastrados.count { it.isOnline() }
        val simsAtivosCount = agentesCadastrados.filter { it.isOnline() }.size * 2

        val indiceRaw = AgentClusterManager.obterIndiceSequenciaAtual(this)
        val agenteDaVez = agentesCadastrados.getOrNull(indiceRaw)
            ?: agentesCadastrados.firstOrNull { it.ativo && it.isOnline() && !it.atingiuLimite() }
            ?: agentesCadastrados.firstOrNull { it.ativo && !it.atingiuLimite() }
            ?: agentesCadastrados.firstOrNull { it.ativo }
            ?: agentesCadastrados.firstOrNull()

        val indiceVez = if (agenteDaVez != null) {
            agentesCadastrados.indexOfFirst { it.agenteId == agenteDaVez.agenteId }.coerceAtLeast(0)
        } else 0

        if (agenteDaVez != null && indiceRaw != indiceVez) {
            AgentClusterManager.definirIndiceSequenciaManual(this, indiceVez)
        }

        val agenteDaVezNome = agenteDaVez?.agenteId ?: "Nenhum"
        val simDaVez = if (agenteDaVez != null && agenteDaVez.sim1Usados <= agenteDaVez.sim2Usados) 1 else 2

        val retidosBruto = netPrefs.getString("central_pedidos_pendentes", "") ?: ""
        val qtdRetidos = try {
            if (retidosBruto.isBlank()) 0 else org.json.JSONArray(retidosBruto).length()
        } catch (_: Exception) {
            0
        }


        // ------------------------------------------------------------
        // 1. CABEÇALHO SUPERIOR
        // ------------------------------------------------------------
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(14))
        }

        val colTitulo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        colTitulo.addView(txt("Painel de Conexões", 21f, white, true))

        val papelLabel = when (modoPainelSalvo) {
            "BOT" -> "Executor (${AgentClusterManager.obterMeuAgenteId(this)})"
            "SMS" -> "SMS • Canal Secundário"
            else -> "HOST • Central"
        }
        val devCurto = if (meuDeviceId.length > 18) meuDeviceId.take(18) else meuDeviceId
        val subHeader = txt("$papelLabel  •  $devCurto  📋", 11.5f, cSub).apply {
            setPadding(0, dp(3), 0, 0)
            setOnClickListener {
                val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Device ID", meuDeviceId))
                Toast.makeText(this@MainActivity, "Device ID copiado: $meuDeviceId", Toast.LENGTH_SHORT).show()
            }
        }
        colTitulo.addView(subHeader)
        headerRow.addView(colTitulo, LinearLayout.LayoutParams(0, -2, 1f))

        // Badge Status (Conectado / Desligado)
        val pillStatus = TextView(this).apply {
            text = if (netAtiva) "● Conectado" else "● Desligado"
            textSize = 11.5f
            setTextColor(if (netAtiva) green else red)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(11), dp(7), dp(11), dp(7))
            background = roundRect(
                if (netAtiva) cGreenPill else cRedPill,
                if (netAtiva) green else red,
                20
            )
            setOnClickListener {
                netAtiva = !netAtiva
                netPrefs.edit().putBoolean("internet_sync_ativo", netAtiva).apply()
                navegarPara("Conexão")
            }
        }
        headerRow.addView(pillStatus)

        // Botão + (Abrir/Fechar Cadastro)
        val btnAddTop = TextView(this).apply {
            text = "+"
            textSize = 16f
            setTextColor(white)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundRect(cBgCard, cBorder, 18)
            setOnClickListener {
                formNovoAgenteAberto = !formNovoAgenteAberto
                netPrefs.edit().putBoolean("form_novo_agente_aberto", formNovoAgenteAberto).apply()
                navegarPara("Conexão")
            }
        }
        headerRow.addView(
            btnAddTop,
            LinearLayout.LayoutParams(dp(34), dp(34)).apply { leftMargin = dp(8) }
        )

        // Botão Sincronizar Agora
        val btnSyncTop = TextView(this).apply {
            text = "↻"
            textSize = 16f
            setTextColor(cyan)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundRect(cBlueBadge, borderBlue, 18)
            setOnClickListener {
                if (AgentClusterManager.isCentral(this@MainActivity)) {
                    InternetSyncManager.sincronizarCentralInternet(this@MainActivity) {
                        runOnUiThread {
                            SmsOperadoraReceiver.processarPedidosRetidosCentral(this@MainActivity)
                            Toast.makeText(this@MainActivity, "Rede sincronizada!", Toast.LENGTH_SHORT).show()
                            navegarPara("Conexão")
                        }
                    }
                } else {
                    Toast.makeText(this@MainActivity, "Modo Executor ativo.", Toast.LENGTH_SHORT).show()
                    navegarPara("Conexão")
                }
            }
        }
        headerRow.addView(
            btnSyncTop,
            LinearLayout.LayoutParams(dp(34), dp(34)).apply { leftMargin = dp(6) }
        )
        content.addView(headerRow)

        // ------------------------------------------------------------
        // 2. SELETOR UNIFICADO (HOST | BOT | SMS) + SWITCH NET
        // ------------------------------------------------------------
        val rowModo = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }

        val segBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundRect(cBgInner, cBorder, 12)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }

        fun criarTabModo(titulo: String, ativo: Boolean, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = titulo
                textSize = 11.5f
                setTextColor(if (ativo) cyan else cSub)
                setTypeface(null, if (ativo) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(7), dp(16), dp(7))
                background = if (ativo) roundRect(cBgCard, cBorder, 9) else null
                setOnClickListener { onClick() }
            }
        }

        segBox.addView(criarTabModo("HOST", modoPainelSalvo == "HOST") {
            AgentClusterManager.definirPapelDispositivo(this@MainActivity, AgentClusterManager.PAPEL_CENTRAL)
            netPrefs.edit().putString("modo_painel_conexoes", "HOST").apply()
            navegarPara("Conexão")
        })
        segBox.addView(criarTabModo("BOT", modoPainelSalvo == "BOT") {
            AgentClusterManager.definirPapelDispositivo(this@MainActivity, AgentClusterManager.PAPEL_EXECUTOR)
            netPrefs.edit().putString("modo_painel_conexoes", "BOT").apply()
            navegarPara("Conexão")
        })
        segBox.addView(criarTabModo("SMS", modoPainelSalvo == "SMS") {
            netPrefs.edit().putString("modo_painel_conexoes", "SMS").apply()
            navegarPara("Conexão")
        })

        rowModo.addView(segBox)

        val spacerModo = View(this)
        rowModo.addView(spacerModo, LinearLayout.LayoutParams(0, 1, 1f))

        val switchCanal = Switch(this).apply {
            text = "Net "
            isChecked = netAtiva
            setTextColor(cSub)
            textSize = 11.5f
            setOnCheckedChangeListener { _, marcado ->
                netPrefs.edit().putBoolean("internet_sync_ativo", marcado).apply()
                navegarPara("Conexão")
            }
        }
        rowModo.addView(switchCanal)
        content.addView(rowModo)

        // ------------------------------------------------------------
        // 3. MODO SMS (CANAL SECUNDÁRIO)
        // ------------------------------------------------------------
        if (modoPainelSalvo == "SMS") {
            val enviarAuto = prefsSmsSync.getBoolean("enviar_dados_auto", false)
            val receberAuto = prefsSmsSync.getBoolean("receber_dados_auto", false)
            val autoAtiva = enviarAuto || receberAuto

            val cardSms = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundRect(cBgCard, borderBlue, 16)
                setPadding(dp(16), dp(16), dp(16), dp(16))
            }

            // Topo do cartão: título + pill Automática/Manual
            val rowTopoSms = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            rowTopoSms.addView(
                txt("SINCRONIZAÇÃO POR SMS", 11.5f, cyan, true),
                LinearLayout.LayoutParams(0, -2, 1f)
            )

            val pillAutoSms = TextView(this).apply {
                text = if (autoAtiva) "● Automática" else "● Manual"
                textSize = 11f
                setTextColor(if (autoAtiva) green else red)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = roundRect(
                    if (autoAtiva) cGreenPill else cRedPill,
                    if (autoAtiva) green else red,
                    16
                )
                setOnClickListener {
                    val novoEstado = !autoAtiva
                    prefsSmsSync.edit()
                        .putBoolean("enviar_dados_auto", novoEstado)
                        .putBoolean("receber_dados_auto", novoEstado)
                        .apply()
                    Toast.makeText(
                        this@MainActivity,
                        if (novoEstado) "Sincronização automática ativada (Envio e Receção)"
                        else "Modo manual ativado (Envio e Receção desligados)",
                        Toast.LENGTH_SHORT
                    ).show()
                    navegarPara("Conexão")
                }
            }
            rowTopoSms.addView(pillAutoSms)
            cardSms.addView(rowTopoSms)

            cardSms.addView(
                txt(
                    "Net enviados: $totalNetEnviados  •  SMS env: $totalSmsEnviados  •  Rec: $totalSmsRecebidos",
                    12f,
                    cSub
                ).apply { setPadding(0, dp(6), 0, dp(12)) }
            )

            // Campo número do outro telemóvel + Guardar
            val rowNumSms = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val campoNumSms = EditText(this).apply {
                setText(prefsSmsSync.getString("numero_outro_telemovel", ""))
                hint = "Número do outro telemóvel"
                inputType = InputType.TYPE_CLASS_PHONE
                setTextColor(white)
                setHintTextColor(cSub)
                textSize = 13f
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundRect(cBgInner, cBorder, 10)
            }
            rowNumSms.addView(campoNumSms, LinearLayout.LayoutParams(0, -2, 1f))

            val btnGuardarNumSms = TextView(this).apply {
                text = "GUARDAR"
                textSize = 11.5f
                setTextColor(Color.BLACK)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(11), dp(14), dp(11))
                background = roundRect(cyan, cyan, 10)
                setOnClickListener {
                    prefsSmsSync.edit().putString("numero_outro_telemovel", campoNumSms.text.toString().trim()).apply()
                    Toast.makeText(this@MainActivity, "Número SMS guardado!", Toast.LENGTH_SHORT).show()
                }
            }
            rowNumSms.addView(btnGuardarNumSms, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
            cardSms.addView(rowNumSms)

            // Switches diretos sincronizados com o pill
            val swEnvAuto = Switch(this).apply {
                text = "Enviar dados automaticamente"
                isChecked = enviarAuto
                setTextColor(white)
                textSize = 12.5f
                setPadding(0, dp(12), 0, dp(4))
                setOnCheckedChangeListener { _, checked ->
                    prefsSmsSync.edit().putBoolean("enviar_dados_auto", checked).apply()
                    navegarPara("Conexão")
                }
            }
            cardSms.addView(swEnvAuto)

            val swRecAuto = Switch(this).apply {
                text = "Receber dados automaticamente"
                isChecked = receberAuto
                setTextColor(white)
                textSize = 12.5f
                setPadding(0, dp(4), 0, dp(12))
                setOnCheckedChangeListener { _, checked ->
                    prefsSmsSync.edit().putBoolean("receber_dados_auto", checked).apply()
                    navegarPara("Conexão")
                }
            }
            cardSms.addView(swRecAuto)

            val btnSyncSmsAgora = TextView(this).apply {
                text = "SINCRONIZAR AGORA"
                textSize = 12.5f
                setTextColor(Color.BLACK)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(12))
                background = roundRect(green, green, 10)
                setOnClickListener {
                    SmsOperadoraReceiver.processarPedidosRetidosCentral(this@MainActivity)
                    Toast.makeText(this@MainActivity, "Sincronização SMS iniciada!", Toast.LENGTH_SHORT).show()
                    navegarPara("Conexão")
                }
            }
            cardSms.addView(btnSyncSmsAgora)

            content.addView(cardSms, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        
        // ------------------------------------------------------------
        // 4. MODO BOT / EXECUTOR
        // ------------------------------------------------------------
            } else if (modoPainelSalvo == "BOT") {
            val cardExec = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundRect(cBgCard, borderBlue, 16)
                setPadding(dp(16), dp(16), dp(16), dp(16))
            }

            cardExec.addView(txt("IDENTIDADE DESTE EXECUTOR", 11f, cyan, true))
            cardExec.addView(
                txt(
                    "Define o mesmo código cadastrado na Cell Mãe (ex: BOT1, AGENTE_1).",
                    12f,
                    cSub
                ).apply { setPadding(0, dp(4), 0, dp(10)) }
            )

            // Campo 1: ID do Agente (ex: BOT1)
            val campoMeuAgente = EditText(this).apply {
                setText(AgentClusterManager.obterMeuAgenteId(this@MainActivity))
                hint = "Ex: BOT1"
                setTextColor(white)
                setHintTextColor(cSub)
                textSize = 14f
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundRect(cBgInner, cBorder, 10)
            }
            cardExec.addView(
                campoMeuAgente,
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
            )

            // Campo 2: ID da Central (HOST) para ligar os dois
            cardExec.addView(
                txt(
                    "CÓDIGO DA CENTRAL (HOST) — DEV_...",
                    11f,
                    cyan,
                    true
                ).apply { setPadding(0, dp(4), 0, dp(4)) }
            )

            val campoClusterId = EditText(this).apply {
                setText(InternetSyncManager.obterClusterId(this@MainActivity))
                hint = "Cole o DEV_... da Cell Mãe"
                setTextColor(white)
                setHintTextColor(cSub)
                textSize = 13.5f
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundRect(cBgInner, cBorder, 10)
            }

            val rowInputExec = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            rowInputExec.addView(campoClusterId, LinearLayout.LayoutParams(0, -2, 1f))

            val btnDefinirExec = TextView(this).apply {
                text = "Ligar"
                textSize = 13f
                setTextColor(Color.BLACK)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(18), dp(11), dp(18), dp(11))
                background = roundRect(green, green, 10)
                setOnClickListener {
                    val idNorm = AgentClusterManager.normalizarAgenteId(campoMeuAgente.text.toString())
                    val clusterId = campoClusterId.text.toString().trim()

                    if (idNorm.isBlank() || clusterId.isBlank()) {
                        Toast.makeText(
                            this@MainActivity,
                            "Preencha o Agente e o código DEV_... da Central.",
                            Toast.LENGTH_SHORT
                        ).show()
                        return@setOnClickListener
                    }

                    AgentClusterManager.definirMeuAgenteId(this@MainActivity, idNorm)
                    InternetSyncManager.definirClusterId(this@MainActivity, clusterId)
                    Toast.makeText(
                        this@MainActivity,
                        "Ligado como $idNorm na Central $clusterId",
                        Toast.LENGTH_SHORT
                    ).show()
                    navegarPara("Conexão")
                }
            }
            rowInputExec.addView(
                btnDefinirExec,
                LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) }
            )
            cardExec.addView(rowInputExec)

            content.addView(
                cardExec,
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
            )
        } else {

            // ------------------------------------------------------------
            // 5. MODO HOST (CENTRAL): GRELHA 2x2 DE INDICADORES
            // ------------------------------------------------------------
            fun criarKpiCard(
                titulo: String,
                valor: String,
                icone: String,
                corBadge: Int,
                corTextoValor: Int = white
            ): LinearLayout {
                return LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = roundRect(cBgCard, cBorder, 16)
                    setPadding(dp(14), dp(14), dp(12), dp(14))

                    val colInfo = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                    }
                    colInfo.addView(txt(titulo, 11.5f, cSub))
                    colInfo.addView(
                        txt(valor, 20f, corTextoValor, true).apply {
                            setPadding(0, dp(4), 0, 0)
                        }
                    )
                    addView(colInfo, LinearLayout.LayoutParams(0, -2, 1f))

                    val badge = TextView(this@MainActivity).apply {
                        text = icone
                        textSize = 16f
                        setTextColor(white)
                        gravity = Gravity.CENTER
                        background = roundRect(corBadge, corBadge, 12)
                    }
                    addView(badge, LinearLayout.LayoutParams(dp(40), dp(40)))
                }
            }

            val gridRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            gridRow1.addView(
                criarKpiCard("Agentes Online", "$onlineCount / ${agentesCadastrados.size}", "📱", cBlueBadge, if (onlineCount > 0) white else red),
                LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) }
            )
            gridRow1.addView(
                criarKpiCard("SIMs Ativos", "$simsAtivosCount", "▣", cPurpleBadge),
                LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) }
            )
            content.addView(gridRow1, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

            val gridRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            gridRow2.addView(
                criarKpiCard("Na vez", agenteDaVezNome, "⚡", cIndigoBadge, cyan),
                LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) }
            )

            val cardAguardando = criarKpiCard("Aguardando", "$qtdRetidos", "◷", cOrangeBadge, if (qtdRetidos > 0) yellow else white).apply {
                setOnClickListener {
                    if (qtdRetidos == 0) {
                        Toast.makeText(this@MainActivity, "Nenhum pedido retido na Central.", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Pedidos Aguardando ($qtdRetidos)")
                        .setMessage("Queres tentar despachar novamente para o agente online ou limpar os pedidos retidos?")
                        .setPositiveButton("Despachar agora") { _, _ ->
                            SmsOperadoraReceiver.processarPedidosRetidosCentral(this@MainActivity)
                            navegarPara("Conexão")
                        }
                        .setNegativeButton("Limpar retidos") { _, _ ->
                            netPrefs.edit().remove("central_pedidos_pendentes").commit()
                            Toast.makeText(this@MainActivity, "Pedidos retidos limpos.", Toast.LENGTH_SHORT).show()
                            navegarPara("Conexão")
                        }
                        .setNeutralButton("Cancelar", null)
                        .show()
                }
            }
            gridRow2.addView(cardAguardando, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
            content.addView(gridRow2, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

            // ------------------------------------------------------------
            // 6. NOVO CARTÃO: NGUIRAZE NET — FILA DE ENVIOS (AO VIVO)
            // ------------------------------------------------------------
            val cBgFila = android.graphics.Color.parseColor("#111722")
            val cBgMetric = android.graphics.Color.parseColor("#17202E")
            val cBorderFila = android.graphics.Color.parseColor("#2A3548")
            val cGold = android.graphics.Color.parseColor("#F5B041")
            val cGoldBg = android.graphics.Color.parseColor("#2B2314")
            val cLiveBg = android.graphics.Color.parseColor("#3B1B22")
            val cLiveBorder = android.graphics.Color.parseColor("#8F2D3B")
            val cLiveRed = android.graphics.Color.parseColor("#FF5C6C")

            val tempoMedioTexto = run {
                val raw = netPrefs.getString("ultimos_tempos_envio", "") ?: ""
                val lista = raw.split(",").mapNotNull { it.toLongOrNull() }
                if (lista.isEmpty()) "—"
                else {
                    val media = lista.average().toInt()
                    if (media >= 60) "${media / 60}m${media % 60}s" else "${media}s"
                }
            }

            val cardFilaRt = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundRect(cBgFila, cBorderFila, 18)
                setPadding(dp(16), dp(16), dp(16), dp(16))
            }

            // Topo: "NGUIRAZE NET" + badge "● AO VIVO"
            val rowFilaTopo = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val colTituloFila = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            colTituloFila.addView(txt("NGUIRAZE NET", 10.5f, cGold, true))
            colTituloFila.addView(txt("Fila de envios", 20f, white, true))
            val horaAgora = java.text.SimpleDateFormat("dd MMM yyyy HH:mm:ss", java.util.Locale.getDefault())
                .format(java.util.Date())
            val txtAtualizadoFila = txt("Actualizado $horaAgora • CAT", 10.5f, cSub).apply {
                setPadding(0, dp(2), 0, 0)
            }
            colTituloFila.addView(txtAtualizadoFila)
            rowFilaTopo.addView(colTituloFila, LinearLayout.LayoutParams(0, -2, 1f))

            val badgeAoVivo = TextView(this).apply {
                text = "● AO VIVO"
                textSize = 10.5f
                setTextColor(cLiveRed)
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = roundRect(cLiveBg, cLiveBorder, 14)
            }
            rowFilaTopo.addView(badgeAoVivo)
            cardFilaRt.addView(rowFilaTopo, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

            // 3 Mini-cartões de resumo: A enviar | A indicar número | Tempo médio
            fun criarMiniMetric(corBarra: Int, valorInicial: String, label: String): Pair<LinearLayout, TextView> {
                lateinit var tvVal: TextView
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = roundRect(cBgMetric, cBorderFila, 12)
                    setPadding(dp(12), dp(10), dp(12), dp(10))

                    val barra = View(this@MainActivity).apply {
                        background = roundRect(corBarra, corBarra, 2)
                    }
                    addView(barra, LinearLayout.LayoutParams(dp(18), dp(3)).apply { bottomMargin = dp(8) })

                    tvVal = txt(valorInicial, 20f, white, true)
                    addView(tvVal)
                    addView(txt(label, 10.5f, cSub))
                }
                return Pair(box, tvVal)
            }

            val (boxEnviar, tvQtdEnviar) = criarMiniMetric(android.graphics.Color.parseColor("#3B82F6"), "$qtdRetidos", "A enviar")
            val (boxIndicar, _) = criarMiniMetric(cGold, "0", "A indicar número")
            val (boxTempo, _) = criarMiniMetric(green, tempoMedioTexto, "Tempo médio")

            val rowMetrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowMetrics.addView(boxEnviar, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(5) })
            rowMetrics.addView(boxIndicar, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(5); rightMargin = dp(5) })
            rowMetrics.addView(boxTempo, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(5) })
            cardFilaRt.addView(rowMetrics, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

            // Título "ORDEM DE ATENDIMENTO"
            cardFilaRt.addView(
                txt("ORDEM DE ATENDIMENTO", 10f, cSub, true).apply {
                    setPadding(0, 0, 0, dp(8))
                }
            )

            // Cartão dourado do pedido em curso
            val cardOrdem = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundRect(cGoldBg, cGold, 14)
                setPadding(dp(12), dp(12), dp(12), dp(12))
            }

            val rowOrdemInfo = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val badgePos = txt("01", 12f, cGold, true).apply { setPadding(0, 0, dp(8), 0) }
            rowOrdemInfo.addView(badgePos)

            val badgeIdOrdem = TextView(this).apply {
                text = agenteDaVezNome.take(2).uppercase()
                textSize = 11f
                setTextColor(white)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = roundRect(android.graphics.Color.parseColor("#14B8A6"), android.graphics.Color.parseColor("#14B8A6"), 20)
            }
            rowOrdemInfo.addView(badgeIdOrdem, LinearLayout.LayoutParams(dp(30), dp(30)).apply { rightMargin = dp(10) })

            val colCliente = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val txtClienteOrdem = txt(
                if (qtdRetidos > 0) "$qtdRetidos pedido(s) retido(s)" else "Fila livre",
                14f,
                white,
                true
            )
            val txtResumoFilaRt = txt(
                if (qtdRetidos > 0) "A aguardar agente online..." else "Sem pedidos no momento",
                11.5f,
                cSub
            )
            colCliente.addView(txtClienteOrdem)
            colCliente.addView(txtResumoFilaRt)
            rowOrdemInfo.addView(colCliente, LinearLayout.LayoutParams(0, -2, 1f))

            val colEstado = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
            }
            val badgeEstado = TextView(this).apply {
                text = if (qtdRetidos > 0) "● A enviar" else "● Livre"
                textSize = 10f
                setTextColor(if (qtdRetidos > 0) cyan else green)
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                background = roundRect(cBgMetric, cBorderFila, 10)
            }
            val txtTempoOrdem = txt("—", 10.5f, cSub).apply { setPadding(0, dp(4), 0, 0) }
            colEstado.addView(badgeEstado)
            colEstado.addView(txtTempoOrdem)
            rowOrdemInfo.addView(colEstado)

            cardOrdem.addView(rowOrdemInfo)

            // Barra de progresso fina
            val barraFundo = View(this).apply {
                background = roundRect(android.graphics.Color.parseColor("#1E293B"), android.graphics.Color.parseColor("#1E293B"), 4)
            }
            cardOrdem.addView(barraFundo, LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(10) })

            cardFilaRt.addView(cardOrdem, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

            // Rodapé: "Trocar ⇄ PP • SIM 2" + "Ver Fila (X) →"
            val rowFilaRodape = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val btnTrocarTurno = TextView(this).apply {
                text = "Trocar ⇄ $agenteDaVezNome • SIM $simDaVez"
                textSize = 11.5f
                setTextColor(white)
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                background = roundRect(cBgCard, cBorder, 10)
                setOnClickListener {
                    if (agentesCadastrados.isNotEmpty()) {
                        val proximoIdx = (indiceVez + 1) % agentesCadastrados.size
                        AgentClusterManager.definirIndiceSequenciaManual(this@MainActivity, proximoIdx)
                        val novoAg = agentesCadastrados[proximoIdx].agenteId
                        Toast.makeText(this@MainActivity, "Turno alterado para $novoAg", Toast.LENGTH_SHORT).show()
                        navegarPara("Conexão")
                    }
                }
            }
            rowFilaRodape.addView(btnTrocarTurno)
            rowFilaRodape.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

                      val linkVerFila = txt("Ver Fila ($qtdRetidos) →", 12f, cGold, true).apply {
                setPadding(dp(4), dp(4), dp(4), dp(4))
                setOnClickListener { mostrarDetalhesFilaPendente() }
            }
            rowFilaRodape.addView(linkVerFila)
            cardFilaRt.addView(rowFilaRodape)

            content.addView(cardFilaRt, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

            // Atualiza em tempo real direto da pasta isolada do cluster
            if (netAtiva && urlFirebaseAtual.isNotBlank()) {
                Thread {
                    try {
                        val urlLimpa = urlFirebaseAtual.trimEnd('/')
                        val clusterId = InternetSyncManager.obterClusterId(this@MainActivity)
                        val baseSend = "$urlLimpa/ngsync_clusters/$clusterId/ngsync_send"

                        val conn = java.net.URL("$baseSend.json").openConnection() as java.net.HttpURLConnection
                        conn.requestMethod = "GET"
                        conn.useCaches = false
                        conn.setRequestProperty("Cache-Control", "no-cache")
                        conn.connectTimeout = 4000
                        conn.readTimeout = 4000
                        if (conn.responseCode == 200) {
                            val body = conn.inputStream.bufferedReader().readText()
                            var emCurso: org.json.JSONObject? = null
                            var emCursoKey = ""
                            var primeiroPendente: org.json.JSONObject? = null
                            var primeiroPendenteKey = ""
                            var pendentes = 0
                            if (body.isNotBlank() && body != "null") {
                                val json = org.json.JSONObject(body)
                                val keys = json.keys()
                                while (keys.hasNext()) {
                                    val k = keys.next()
                                    val obj = json.optJSONObject(k) ?: continue
                                    val st = obj.optString("status", "")
                                    if (st == "PENDENTE") {
                                        pendentes++
                                        if (primeiroPendente == null) {
                                            primeiroPendente = obj
                                            primeiroPendenteKey = k
                                        }
                                    } else if (st == "RESERVADO" && emCurso == null) {
                                        emCurso = obj
                                        emCursoKey = k
                                    }
                                }
                            }
                            val totalAtivos = qtdRetidos + pendentes + (if (emCurso != null) 1 else 0)
                            val itemAlvo = emCurso ?: primeiroPendente
                            val keyAlvo = if (emCurso != null) emCursoKey else primeiroPendenteKey
                            val isReservado = emCurso != null

                            runOnUiThread {
                                tvQtdEnviar.text = "$totalAtivos"
                                if (itemAlvo != null) {
                                    val ag = itemAlvo.optString("agenteId", agenteDaVezNome)
                                    val sim = itemAlvo.optInt("sim", simDaVez)
                                    val numRaw = itemAlvo.optString("numero", "—")
                                    val mb = itemAlvo.optInt("megas", 0)
                                    val ts = itemAlvo.optLong("timestamp", 0L)

                                    badgeIdOrdem.text = ag.take(2).uppercase()
                                    txtClienteOrdem.text = if (isReservado) numRaw else "$numRaw ($pendentes pend.)"
                                    txtResumoFilaRt.text = "$mb MB • $ag • SIM $sim"
                                    badgeEstado.text = if (isReservado) "● A enviar" else "● Pendente"
                                    badgeEstado.setTextColor(if (isReservado) cyan else cGold)
                                    if (ts > 0L) {
                                        val seg = ((System.currentTimeMillis() - ts) / 1000L).coerceAtLeast(0L)
                                        txtTempoOrdem.text = if (seg >= 60) "${seg / 60}m${(seg % 60).toString().padStart(2, '0')}s" else "${seg}s"
                                    } else {
                                        txtTempoOrdem.text = "agora"
                                    }

                                    // Agora funciona tanto para RESERVADO quanto para PENDENTE
                                    cardOrdem.setOnClickListener {
                                        android.app.AlertDialog.Builder(this@MainActivity)
                                            .setTitle(if (isReservado) "Pedido em curso no Firebase" else "Pedido pendente no Firebase")
                                            .setMessage("Chave: $keyAlvo\nAgente: $ag (SIM $sim)\nNúmero: $numRaw • $mb MB\n\nURL: $baseSend/$keyAlvo.json")
                                            .setNegativeButton("Fechar", null)
                                            .setPositiveButton("Apagar do Firebase") { _, _ ->
                                                Thread {
                                                    try {
                                                        val del = java.net.URL("$baseSend/$keyAlvo.json").openConnection() as java.net.HttpURLConnection
                                                        del.requestMethod = "DELETE"
                                                        del.connectTimeout = 4000
                                                        del.readTimeout = 4000
                                                        val code = del.responseCode
                                                        del.disconnect()
                                                        runOnUiThread {
                                                            Toast.makeText(
                                                                this@MainActivity,
                                                                if (code in 200..299) "Pedido $keyAlvo apagado!" else "Erro ao apagar ($code)",
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                            navegarPara("Conexão")
                                                        }
                                                    } catch (e: Exception) {
                                                        runOnUiThread {
                                                            Toast.makeText(this@MainActivity, "Falha ao apagar: ${e.message}", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                }.start()
                                            }
                                            .show()
                                    }
                                } else {
                                    txtClienteOrdem.text = if (qtdRetidos > 0) "$qtdRetidos pedido(s) retido(s)" else "Fila livre"
                                    txtResumoFilaRt.text = if (qtdRetidos > 0) "A aguardar agente online..." else "Sem pedidos no momento"
                                    badgeEstado.text = if (qtdRetidos > 0) "● A enviar" else "● Livre"
                                    badgeEstado.setTextColor(if (qtdRetidos > 0) cyan else green)
                                    txtTempoOrdem.text = "—"
                                    cardOrdem.setOnClickListener(null)
                                }
                                linkVerFila.text = "Ver Fila ($totalAtivos) →"
                            }
                        }
                        conn.disconnect()
                    } catch (_: Exception) {
                    }
                }.start()
            }

            
            // ------------------------------------------------------------
            // 7. SECÇÃO AGENTES (CARROSSEL HORIZONTAL)
            // ------------------------------------------------------------
            val headerAgentes = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(10))
            }
            headerAgentes.addView(
                txt("Agentes (${agentesCadastrados.size})", 15.5f, white, true),
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            val linkNovoAgente = txt(
                if (formNovoAgenteAberto) "Fechar cadastro ✕" else "+ Novo agente →",
                12.5f,
                cyan,
                true
            ).apply {
                setOnClickListener {
                    formNovoAgenteAberto = !formNovoAgenteAberto
                    netPrefs.edit().putBoolean("form_novo_agente_aberto", formNovoAgenteAberto).apply()
                    navegarPara("Conexão")
                }
            }
            headerAgentes.addView(linkNovoAgente)
            content.addView(headerAgentes)

            val scrollAgentes = android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
            }
            val rowCardsAgentes = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            agentesCadastrados.forEachIndexed { idx, ag ->
                val online = ag.isOnline()
                val naVez = idx == indiceVez

                val cardAg = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = roundRect(
                        cBgCard,
                        if (naVez) cyan else if (online) Color.parseColor("#1D3B32") else cBorder,
                        16
                    )
                    setPadding(dp(14), dp(14), dp(14), dp(12))
                }

                val topAg = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val iconTel = TextView(this).apply {
                    text = "📱"
                    textSize = 15f
                    gravity = Gravity.CENTER
                    background = roundRect(
                        if (online) cGreenPill else cBgInner,
                        if (online) green else cBorder,
                        10
                    )
                }
                topAg.addView(iconTel, LinearLayout.LayoutParams(dp(36), dp(36)))

                val colNomeAg = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), 0, dp(4), 0)
                }
                colNomeAg.addView(txt(ag.agenteId, 13.5f, white, true))
                val nomeCurto = ag.nome.ifBlank { "Sem nome" }
                colNomeAg.addView(
                    txt("$nomeCurto • ${ag.concluidosHoje}/${ag.limiteDiario}", 11f, cSub)
                        .apply { setPadding(0, dp(2), 0, 0) }
                )
                topAg.addView(colNomeAg, LinearLayout.LayoutParams(0, -2, 1f))

                if (agentesCadastrados.size > 1) {
                    val btnDel = TextView(this).apply {
                        text = "✕"
                        textSize = 12f
                        setTextColor(cSub)
                        setPadding(dp(6), dp(2), dp(2), dp(6))
                        setOnClickListener {
                            AgentClusterManager.removerAgente(this@MainActivity, ag.agenteId)
                            navegarPara("Conexão")
                        }
                    }
                    topAg.addView(btnDel)
                }
                cardAg.addView(topAg)

                val totalSims = ag.sim1Usados + ag.sim2Usados
                val limiteSims = 20
                val corTotalSims = if (totalSims >= 15) Color.parseColor("#F59E0B") else Color.parseColor("#38BDF8")

                val caixaSims = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = roundRect(Color.parseColor("#0B0F17"), Color.parseColor("#1E293B"), 10)
                }
                val colSimsEsq = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                colSimsEsq.addView(TextView(this).apply {
                    text = "SIM1: ${ag.sim1Usados}"
                    textSize = 11f
                    typeface = Typeface.MONOSPACE
                    setTextColor(Color.parseColor("#CBD5E1"))
                })
                colSimsEsq.addView(TextView(this).apply {
                    text = "SIM2: ${ag.sim2Usados}"
                    textSize = 11f
                    typeface = Typeface.MONOSPACE
                    setTextColor(Color.parseColor("#CBD5E1"))
                    setPadding(0, dp(2), 0, 0)
                })
                caixaSims.addView(colSimsEsq, LinearLayout.LayoutParams(0, -2, 1f))
                caixaSims.addView(TextView(this).apply {
                    text = "$totalSims/$limiteSims"
                    textSize = 17f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    setTextColor(corTotalSims)
                })
                cardAg.addView(caixaSims, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(10) })

                val botAg = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                botAg.addView(
                    txt(if (online) "● Online" else "● Offline", 11.5f, if (online) green else red, true),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                val pillVez = TextView(this).apply {
                    text = if (naVez) "★ Na vez" else "Na vez"
                    textSize = 11f
                    setTextColor(if (naVez) Color.BLACK else white)
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(dp(11), dp(5), dp(11), dp(5))
                    background = roundRect(if (naVez) cyan else cBgInner, if (naVez) cyan else cBorder, 14)
                    setOnClickListener {
                        AgentClusterManager.definirIndiceSequenciaManual(this@MainActivity, idx)
                        Toast.makeText(this@MainActivity, "Turno definido para ${ag.agenteId}", Toast.LENGTH_SHORT).show()
                        navegarPara("Conexão")
                    }
                }
                botAg.addView(pillVez)
                cardAg.addView(botAg)

                rowCardsAgentes.addView(cardAg, LinearLayout.LayoutParams(dp(225), -2).apply { rightMargin = dp(10) })
            }

            scrollAgentes.addView(rowCardsAgentes)
            content.addView(scrollAgentes, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })

            // ------------------------------------------------------------
            // 8. FORMULÁRIO EXPANSÍVEL: CADASTRAR / ATUALIZAR AGENTE
            // ------------------------------------------------------------
            if (formNovoAgenteAberto) {
                val boxForm = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = roundRect(cBgCard, borderBlue, 16)
                    setPadding(dp(14), dp(14), dp(14), dp(14))
                }
                boxForm.addView(txt("CADASTRAR / ATUALIZAR AGENTE", 12f, cyan, true))

                val proximoNum = agentesCadastrados.size + 1
                val campoIdNovo = EditText(this).apply {
                    setText("AGENTE_$proximoNum")
                    hint = "Código (ex: AGENTE_2)"
                    setTextColor(white)
                    setHintTextColor(cSub)
                    textSize = 13f
                    setPadding(dp(11), dp(9), dp(11), dp(9))
                    background = roundRect(cBgInner, cBorder, 10)
                }
                boxForm.addView(campoIdNovo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

                val campoNomeNovo = EditText(this).apply {
                    setText("Agente $proximoNum")
                    hint = "Nome do telemóvel (ex: Infinix Hot 10i)"
                    setTextColor(white)
                    setHintTextColor(cSub)
                    textSize = 13f
                    setPadding(dp(11), dp(9), dp(11), dp(9))
                    background = roundRect(cBgInner, cBorder, 10)
                }
                boxForm.addView(campoNomeNovo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

                val rowSmsLim = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val campoSmsNovo = EditText(this).apply {
                    hint = "SMS Reserva (84xxxxxxx)"
                    inputType = InputType.TYPE_CLASS_PHONE
                    setTextColor(white)
                    setHintTextColor(cSub)
                    textSize = 13f
                    setPadding(dp(11), dp(9), dp(11), dp(9))
                    background = roundRect(cBgInner, cBorder, 10)
                }
                rowSmsLim.addView(campoSmsNovo, LinearLayout.LayoutParams(0, -2, 1.4f))

                val campoLimiteNovo = EditText(this).apply {
                    setText("20")
                    hint = "Limite"
                    inputType = InputType.TYPE_CLASS_NUMBER
                    setTextColor(white)
                    setHintTextColor(cSub)
                    textSize = 13f
                    setPadding(dp(11), dp(9), dp(11), dp(9))
                    background = roundRect(cBgInner, cBorder, 10)
                }
                rowSmsLim.addView(campoLimiteNovo, LinearLayout.LayoutParams(0, -2, 0.7f).apply { leftMargin = dp(6) })
                boxForm.addView(rowSmsLim, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

                val btnGuardarAg = TextView(this).apply {
                    text = "+ GUARDAR AGENTE"
                    textSize = 13f
                    setTextColor(Color.BLACK)
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(12), 0, dp(12))
                    background = roundRect(green, green, 10)
                    setOnClickListener {
                        val idAg = campoIdNovo.text.toString()
                        val nomeAg = campoNomeNovo.text.toString().trim()
                        val smsAg = campoSmsNovo.text.toString().trim()
                        val limAg = campoLimiteNovo.text.toString().toIntOrNull() ?: 20

                        AgentClusterManager.salvarOuAtualizarAgente(
                            context = this@MainActivity,
                            agenteId = idAg,
                            nome = nomeAg,
                            numeroSms = smsAg,
                            limiteDiario = limAg,
                            ativo = true
                        )
                        netPrefs.edit().putBoolean("form_novo_agente_aberto", false).apply()
                        Toast.makeText(this@MainActivity, "Agente ${AgentClusterManager.normalizarAgenteId(idAg)} guardado!", Toast.LENGTH_SHORT).show()
                        navegarPara("Conexão")
                    }
                }
                boxForm.addView(btnGuardarAg, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

                boxForm.addView(txt("URL Firebase Realtime Database", 11f, cSub, true).apply { setPadding(0, dp(12), 0, dp(4)) })
                val campoUrlFb = EditText(this).apply {
                    setText(urlFirebaseAtual)
                    hint = InternetSyncManager.URL_PADRAO_FIREBASE
                    inputType = InputType.TYPE_TEXT_VARIATION_URI
                    setTextColor(white)
                    setHintTextColor(cSub)
                    textSize = 12f
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = roundRect(cBgInner, cBorder, 10)
                }
                boxForm.addView(campoUrlFb)

                val rowBtnsFb = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val btnSalvarFb = TextView(this).apply {
                    text = "Guardar URL"
                    textSize = 12f
                    setTextColor(white)
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(10), 0, dp(10))
                    background = roundRect(cardNavy, borderBlue, 10)
                    setOnClickListener {
                        InternetSyncManager.guardarBaseUrl(this@MainActivity, campoUrlFb.text.toString())
                        Toast.makeText(this@MainActivity, "URL Firebase guardada!", Toast.LENGTH_SHORT).show()
                    }
                }
                rowBtnsFb.addView(btnSalvarFb, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(5) })

                val btnTestarFb = TextView(this).apply {
                    text = "Testar Ligação"
                    textSize = 12f
                    setTextColor(cyan)
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(10), 0, dp(10))
                    background = roundRect(cBlueBadge, borderBlue, 10)
                    setOnClickListener {
                        val u = campoUrlFb.text.toString()
                        InternetSyncManager.guardarBaseUrl(this@MainActivity, u)
                        InternetSyncManager.testarConexao(this@MainActivity, u) { _, msg ->
                            runOnUiThread {
                                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
                rowBtnsFb.addView(btnTestarFb, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(5) })
                boxForm.addView(rowBtnsFb, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

                content.addView(boxForm, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
            }
        }

        // ------------------------------------------------------------
        // 9. SECÇÃO REGISTOS COM FILTROS
        // ------------------------------------------------------------
        val headerRegistos = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(8))
        }
        headerRegistos.addView(txt("Registos", 15.5f, white, true))

        val badgeTotalReg = TextView(this).apply {
            text = "${concluidos.size}"
            textSize = 11f
            setTextColor(cSub)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = roundRect(cBgCard, cBorder, 10)
        }
        headerRegistos.addView(badgeTotalReg, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
        headerRegistos.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        headerRegistos.addView(txt("Net enviados: $totalNetEnviados", 11.5f, cSub))
        content.addView(headerRegistos)

        val rowFiltros = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(10))
        }
        listOf("Todos", "Entregue", "Outros").forEach { opcao ->
            val ativo = filtroRegisto == opcao
            val pillF = TextView(this).apply {
                text = opcao
                textSize = 11.5f
                setTextColor(if (ativo) Color.BLACK else cSub)
                setTypeface(null, if (ativo) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(6), dp(14), dp(6))
                background = roundRect(if (ativo) white else cBgCard, if (ativo) white else cBorder, 16)
                setOnClickListener {
                    netPrefs.edit().putString("filtro_registo_conexao", opcao).apply()
                    navegarPara("Conexão")
                }
            }
            rowFiltros.addView(pillF, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        }
        content.addView(rowFiltros)

        val listaFiltrada = when (filtroRegisto) {
            "Entregue" -> concluidos.filter { it.status.equals("Entregue", ignoreCase = true) }
            "Outros" -> concluidos.filter { !it.status.equals("Entregue", ignoreCase = true) }
            else -> concluidos
        }.take(6)

        if (listaFiltrada.isEmpty()) {
            content.addView(txt("Sem registos neste filtro.", 12f, cSub).apply { setPadding(0, dp(6), 0, dp(12)) })
        } else {
            listaFiltrada.forEach { content.addView(buildTransacaoRow(it)) }
        }
    }


    private fun mostrarDetalhesFilaPendente() {
        val netPrefs = getSharedPreferences("nguiraze_net_dados", MODE_PRIVATE)
        val retidosBruto = netPrefs.getString("central_pedidos_pendentes", "") ?: ""

        val array = try {
            if (retidosBruto.isBlank()) org.json.JSONArray() else org.json.JSONArray(retidosBruto)
        } catch (_: Exception) {
            org.json.JSONArray()
        }

        if (array.length() == 0) {
            Toast.makeText(this, "Sem pedidos pendentes na Central.", Toast.LENGTH_SHORT).show()
            navegarPara("Fila")
            return
        }

        val sb = StringBuilder()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i)
            if (obj != null) {
                val numero = obj.optString("numero", obj.optString("numeroCliente", "—"))
                val megas = obj.optString("megas", "—")
                val nome = obj.optString("nomeCliente", "").trim()
                val agente = obj.optString("agenteId", obj.optString("agente", ""))
                val sim = obj.optInt("sim", 0)

                val linhaNome = if (nome.isNotBlank()) " ($nome)" else ""
                val linhaDestino = if (agente.isNotBlank()) {
                    if (sim in 1..2) " • $agente (SIM $sim)" else " • $agente"
                } else ""

                sb.append("${i + 1}. $numero$linhaNome — $megas MB$linhaDestino\n")
            } else {
                sb.append("${i + 1}. ${array.optString(i)}\n")
            }
        }

        AlertDialog.Builder(this)
            .setTitle("Fila Pendente (${array.length()})")
            .setMessage(sb.toString().trim())
            .setPositiveButton("Despachar agora") { _, _ ->
                SmsOperadoraReceiver.processarPedidosRetidosCentral(this)
                Toast.makeText(this, "A tentar despachar pedidos retidos...", Toast.LENGTH_SHORT).show()
                navegarPara("Conexão")
            }
            .setNeutralButton("Abrir Fila") { _, _ ->
                navegarPara("Fila")
            }
            .setNegativeButton("Fechar", null)
            .show()
    }


    // ============================================================
    // PÁGINA META — NGUIRAZE NET
    // ============================================================

    private fun calcularGbTotal(): Double {
        return concluidos
            .filter { it.status.equals("Entregue", ignoreCase = true) }
            .sumOf { it.megas.toDouble() } / 1024.0
    }

    private fun calcularGbPorSim(sim: Int): Double {
        return concluidos
            .filter {
                it.status.equals("Entregue", ignoreCase = true) &&
                    it.simInfo.trim().equals("SIM $sim", ignoreCase = true)
            }
            .sumOf { it.megas.toDouble() } / 1024.0
    }


    private fun neoGlassCard(
        strokeColor: Int,
        fillTop: Int = android.graphics.Color.parseColor("#111B2E"),
        fillBottom: Int = android.graphics.Color.parseColor("#0B1220"),
        radiusDp: Int = 16,
        strokeDp: Int = 1
    ): LinearLayout {
        val bg = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(fillTop, fillBottom)
        ).apply {
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(strokeDp), strokeColor)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
    }

    private fun neoPill(
        fillColor: Int,
        strokeColor: Int,
        radiusDp: Int = 20
    ): android.graphics.drawable.GradientDrawable {
        return android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fillColor)
            setStroke(dp(1), strokeColor)
        }
    }

        private fun telaMeta() {
        custoPorGb = preferencias.getFloat("custo_por_gb_real", 18.7f).toDouble()
        var lucroPorGb = preferencias.getFloat("lucro_por_gb_real", 4.3f).toDouble()
        metaGb = preferencias.getInt("meta_gb_real", metaGb.coerceAtLeast(1)).coerceAtLeast(1)

        val formato = Locale.US
        val cBgDark = android.graphics.Color.parseColor("#080D17")
        val cCardTop = android.graphics.Color.parseColor("#121D33")
        val cCardBot = android.graphics.Color.parseColor("#0B1322")
        val cBorderSoft = android.graphics.Color.parseColor("#1E3152")
        val cCyan = android.graphics.Color.parseColor("#16E0BD")
        val cCyanGlow = android.graphics.Color.parseColor("#2416E0BD")
        val cGreen = android.graphics.Color.parseColor("#10B981")
        val cGreenGlow = android.graphics.Color.parseColor("#2410B981")
        val cAmber = android.graphics.Color.parseColor("#F59E0B")
        val cAmberGlow = android.graphics.Color.parseColor("#24F59E0B")
        val cRed = android.graphics.Color.parseColor("#EF4444")
        val cRedGlow = android.graphics.Color.parseColor("#24EF4444")
        val cMuted = android.graphics.Color.parseColor("#8FA3BF")

        val agenteSelecionado = preferencias.getString(
            "painel_agente_selecionado",
            "TODOS"
        ) ?: "TODOS"

        val listaFiltrada = if (agenteSelecionado == "TODOS") {
            concluidos
        } else {
            concluidos.filter {
                val ag = it.agenteId.trim().uppercase().removePrefix("#")
                if (ag.isBlank()) agenteSelecionado == "A1" else ag == agenteSelecionado
            }
        }

        fun calcularGb(status: String): Double {
            return listaFiltrada
                .filter { it.status.equals(status, ignoreCase = true) }
                .sumOf { it.megas.toDouble() } / 1024.0
        }

        val entreguesLista = listaFiltrada.filter { it.status.equals("Entregue", true) }
        val incertosLista = listaFiltrada.filter { it.status.equals("Incerto", true) }
        val falhadosLista = listaFiltrada.filter { it.status.equals("Falhou", true) }

        val gbVendidos = calcularGb("Entregue")
        val gbIncerto = calcularGb("Incerto")
        val gbFalhou = calcularGb("Falhou")

        val totalTentativas = entreguesLista.size + falhadosLista.size
        val taxaEntrega = if (totalTentativas > 0) {
            ((entreguesLista.size * 100.0) / totalTentativas).toInt()
        } else {
            100
        }

        val custoTotal = gbVendidos * custoPorGb
        val lucro = gbVendidos * lucroPorGb
        val receita = custoTotal + lucro
        val margemPct = if (receita > 0.0) ((lucro / receita) * 100.0).toInt() else 0

        // ========================================================
        // CABEÇALHO NEO-GLASS
        // ========================================================
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(12))
        }

        val colTitulo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }

        val linhaTitulo = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dotVerde = View(this).apply {
            background = neoPill(cGreen, cGreen, 6)
        }
        linhaTitulo.addView(
            dotVerde,
            LinearLayout.LayoutParams(dp(8), dp(8)).apply { rightMargin = dp(8) }
        )
        linhaTitulo.addView(txt("Painel de Lucro", 19f, white, true))
        colTitulo.addView(linhaTitulo)

        fun abrirEditorFinanceiro() {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(12), dp(20), dp(4))
            }

            box.addView(txt("Custo por GB (MT):", 12f, lightBlue, true))
            val campoCusto = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(String.format(Locale.US, "%.2f", custoPorGb))
                setPadding(dp(12), dp(8), dp(12), dp(8))
            }
            box.addView(campoCusto)

            box.addView(
                txt("Lucro por GB (MT):", 12f, lightBlue, true).apply {
                    setPadding(0, dp(10), 0, 0)
                }
            )
            val campoLucro = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(String.format(Locale.US, "%.2f", lucroPorGb))
                setPadding(dp(12), dp(8), dp(12), dp(8))
            }
            box.addView(campoLucro)

            box.addView(
                txt("Meta mensal (GB):", 12f, lightBlue, true).apply {
                    setPadding(0, dp(10), 0, 0)
                }
            )
            val campoMeta = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(metaGb.toString())
                setPadding(dp(12), dp(8), dp(12), dp(8))
            }
            box.addView(campoMeta)

            android.app.AlertDialog.Builder(this)
                .setTitle("Configuração Financeira")
                .setView(box)
                .setPositiveButton("Guardar") { _, _ ->
                    val novoCusto = campoCusto.text.toString().replace(",", ".").toDoubleOrNull()
                    val novoLucro = campoLucro.text.toString().replace(",", ".").toDoubleOrNull()
                    val novaMeta = campoMeta.text.toString().toIntOrNull()
                    val ed = preferencias.edit()
                    if (novoCusto != null && novoCusto >= 0.0) {
                        custoPorGb = novoCusto
                        ed.putFloat("custo_por_gb_real", novoCusto.toFloat())
                    }
                    if (novoLucro != null && novoLucro >= 0.0) {
                        lucroPorGb = novoLucro
                        ed.putFloat("lucro_por_gb_real", novoLucro.toFloat())
                    }
                    if (novaMeta != null && novaMeta > 0) {
                        metaGb = novaMeta
                        ed.putInt("meta_gb_real", novaMeta)
                    }
                    ed.apply()
                    navegarPara("Meta")
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }

        val pillCusto = TextView(this).apply {
            text = String.format(formato, "Custo: %.1f MT/GB • Lucro: %.1f MT/GB  ✎", custoPorGb, lucroPorGb)
            textSize = 11f
            setTextColor(cMuted)
            background = neoPill(android.graphics.Color.parseColor("#111C30"), cBorderSoft, 10)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setOnClickListener { abrirEditorFinanceiro() }
        }
        colTitulo.addView(
            pillCusto,
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) }
        )
        header.addView(colTitulo)

        val btnMais = TextView(this).apply {
            text = "+"
            textSize = 18f
            setTextColor(cCyan)
            gravity = Gravity.CENTER
            background = neoPill(android.graphics.Color.parseColor("#112636"), cCyan, 12)
            setOnClickListener { abrirEditorFinanceiro() }
        }
        header.addView(btnMais, LinearLayout.LayoutParams(dp(38), dp(38)))
        content.addView(header)


        // ========================================================
        // BARRA DE META MENSAL
        // ========================================================
        val progressoMeta = (gbVendidos / metaGb.toDouble()).toFloat().coerceIn(0f, 1f)
        val pctMeta = (progressoMeta * 100).toInt()
        val faltamGb = (metaGb - gbVendidos).coerceAtLeast(0.0)

        val cardMeta = neoGlassCard(cBorderSoft, cCardTop, cCardBot, 14, 1).apply {
            val topM = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            topM.addView(
                txt("META: %.2f / %d GB (%d%%)".format(formato, gbVendidos, metaGb, pctMeta), 11f, cCyan, true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
            )
            topM.addView(
                txt(
                    if (faltamGb > 0) "Faltam %.2f GB".format(formato, faltamGb) else "Meta atingida!",
                    10f,
                    if (faltamGb > 0) cMuted else cGreen,
                    true
                )
            )
            addView(topM)

            val track = LinearLayout(this@MainActivity).apply {
                background = neoPill(android.graphics.Color.parseColor("#070E1A"), cBorderSoft, 8)
                setPadding(dp(2), dp(2), dp(2), dp(2))
            }
            val fillPct = progressoMeta.coerceAtLeast(if (gbVendidos > 0) 0.04f else 0f)
            val fill = View(this@MainActivity).apply {
                background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(cCyan, cGreen)
                ).apply { cornerRadius = dp(6).toFloat() }
            }
            track.addView(fill, LinearLayout.LayoutParams(0, dp(7), fillPct))
            if (fillPct < 1f) {
                track.addView(View(this@MainActivity), LinearLayout.LayoutParams(0, dp(7), 1f - fillPct))
            }
            addView(track, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
        }
        content.addView(cardMeta, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        // ========================================================
        // CARTÕES KPI 2x2 NEO-GLASS
        // ========================================================
        fun criarKpi(
            nome: String,
            valor: String,
            cor: Int,
            corGlow: Int,
            detalhe: String,
            icone: String
        ): LinearLayout {
            return neoGlassCard(cor, corGlow, cCardBot, 16, 1).apply {
                val topo = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                topo.addView(
                    txt(nome, 10f, cMuted, true).apply {
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                )
                val badge = TextView(this@MainActivity).apply {
                    text = icone
                    textSize = 11f
                    setTextColor(cor)
                    gravity = Gravity.CENTER
                    background = neoPill(cBgDark, cor, 14)
                }
                topo.addView(badge, LinearLayout.LayoutParams(dp(24), dp(24)))
                addView(topo)

                addView(
                    txt(valor, 21f, cor, true).apply {
                        setPadding(0, dp(8), 0, dp(4))
                    }
                )
                addView(txt(detalhe, 10f, cMuted))
            }
        }

        val linha1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        linha1.addView(
            criarKpi(
                "GB VENDIDOS",
                "%.2f GB".format(formato, gbVendidos),
                cGreen,
                cGreenGlow,
                "${entreguesLista.size} entregas • $taxaEntrega% taxa",
                "✓"
            ),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(5) }
        )
        linha1.addView(
            criarKpi(
                "INCERTO",
                "%.2f GB".format(formato, gbIncerto),
                cAmber,
                cAmberGlow,
                if (incertosLista.isEmpty()) "0 pendentes • tudo confirm..." else "${incertosLista.size} pendentes",
                "◷"
            ),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(5) }
        )
        content.addView(linha1, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val linha2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val sinalMargem = if (margemPct >= 0) "+$margemPct%" else "$margemPct%"
        linha2.addView(
            criarKpi(
                "LUCRO",
                "%.1f MT".format(formato, lucro),
                if (lucro >= 0) cCyan else cRed,
                if (lucro >= 0) cCyanGlow else cRedGlow,
                "Custo: %.1f MT • %s marg.".format(formato, custoTotal, sinalMargem),
                "↗"
            ),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(5) }
        )
        linha2.addView(
            criarKpi(
                "GB FALHOU",
                "%.2f GB".format(formato, gbFalhou),
                cRed,
                cRedGlow,
                if (falhadosLista.isEmpty()) "0 falhas • sem erros" else "${falhadosLista.size} falhas • ver log",
                "!"
            ),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(5) }
        )
        content.addView(linha2, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // ============================================================
        // GRÁFICO SEMANAL — BARRAS VERTICAIS NEO-GLASS
        // ============================================================
        val semanaSelecionada = preferencias.getInt(
            "painel_semana_selecionada", 0
        ).coerceIn(0, 3)

            val inicioSemana = java.util.Calendar.getInstance().apply {
            val diasDesdeSegunda = (get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
            add(java.util.Calendar.DAY_OF_MONTH, -diasDesdeSegunda)
            // Agora Sem 4 (i=3) = semana atual, Sem 1 (i=0) = há 3 semanas
            add(java.util.Calendar.DAY_OF_MONTH, -7 * (3 - semanaSelecionada))
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }


        
        // ============================================================
        // DATAS FLEXÍVEIS — PAINEL SEMANAL
        // ============================================================

        val formatosAceites = listOf(
            java.text.SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()),
            java.text.SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()),
            java.text.SimpleDateFormat("dd-MM-yyyy", Locale.getDefault()),
            java.text.SimpleDateFormat("dd/MM", Locale.getDefault())
        ).onEach {
            it.isLenient = false
        }

        fun parsearDataFlexivel(texto: String): java.util.Date? {
            val limpo = texto.trim().substringBefore(" ")

            if (limpo.isBlank()) return null

            limpo.toLongOrNull()?.let { ms ->
                if (ms > 1_000_000_000L) {
                    return java.util.Date(ms)
                }
            }

            for (fmt in formatosAceites) {
                try {
                    val d = fmt.parse(limpo) ?: continue

                    if (fmt.toPattern() == "dd/MM") {
                        val hoje = java.util.Calendar.getInstance()
                        val parsed = java.util.Calendar.getInstance().apply {
                            time = d
                            set(
                                java.util.Calendar.YEAR,
                                hoje.get(java.util.Calendar.YEAR)
                            )
                        }
                        return parsed.time
                    }

                    return d
                } catch (_: Exception) {
                }
            }

            return null
        }

        val diasSemana = listOf(
            "Seg", "Ter", "Qua", "Qui", "Sex", "Sáb", "Dom"
        )

        val dadosSemana = MutableList(7) {
            mutableMapOf(
                "Entregue" to 0.0,
                "Incerto" to 0.0,
                "Falhou" to 0.0
            )
        }

        for (item in listaFiltrada) {
                val dataRegisto = parsearDataFlexivel(item.data)
                ?: parsearDataFlexivel(item.hora)
                ?: continue


            val calendarioRegisto =
                java.util.Calendar.getInstance().apply {
                    time = dataRegisto
                    set(java.util.Calendar.HOUR_OF_DAY, 0)
                    set(java.util.Calendar.MINUTE, 0)
                    set(java.util.Calendar.SECOND, 0)
                    set(java.util.Calendar.MILLISECOND, 0)
                }

            val calendarioFim =
                inicioSemana.clone() as java.util.Calendar

            calendarioFim.add(
                java.util.Calendar.DAY_OF_MONTH,
                7
            )

            if (
                calendarioRegisto.before(inicioSemana) ||
                !calendarioRegisto.before(calendarioFim)
            ) continue

            val indiceDia =
                (calendarioRegisto.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7

            val estado = when {
                item.status.equals("Entregue", true) -> "Entregue"
                item.status.equals("Incerto", true) -> "Incerto"
                item.status.equals("Falhou", true) -> "Falhou"
                else -> null
            } ?: continue

            dadosSemana[indiceDia][estado] =
                (dadosSemana[indiceDia][estado] ?: 0.0) +
                    item.megas.toDouble() / 1024.0
        }



        val maiorValor = dadosSemana.maxOfOrNull { it["Entregue"] ?: 0.0 } ?: 0.0
        val totalSemana = dadosSemana.sumOf { it["Entregue"] ?: 0.0 }

        val graficoCard = neoGlassCard(cBorderSoft, cCardTop, cCardBot, 16, 1)

        val topoGrafico = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topoGrafico.addView(
            txt("GB DISTRIBUÍDOS POR SEMANA", 11f, white, true).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
        )
        val badgeTotalSem = TextView(this).apply {
            text = "%.2f GB".format(formato, totalSemana)
            textSize = 11f
            setTextColor(cCyan)
            background = neoPill(android.graphics.Color.parseColor("#0D2636"), cCyan, 12)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        topoGrafico.addView(badgeTotalSem)
        graficoCard.addView(topoGrafico)

        // SELETOR DE SEMANAS EM PÍLULA
        val seletorSemanas = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = neoPill(android.graphics.Color.parseColor("#070D18"), cBorderSoft, 14)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }

        for (i in 0..3) {
            val ativo = i == semanaSelecionada
            val botao = TextView(this).apply {
                text = "Sem ${i + 1}"
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(if (ativo) android.graphics.Color.parseColor("#05131A") else cMuted)
                setTypeface(null, if (ativo) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                if (ativo) {
                    background = neoPill(cCyan, cCyan, 10)
                }
                setPadding(0, dp(6), 0, dp(6))
                setOnClickListener {
                    preferencias.edit()
                        .putInt("painel_semana_selecionada", i)
                        .apply()
                    navegarPara("Meta")
                }
            }
            seletorSemanas.addView(botao, LinearLayout.LayoutParams(0, -2, 1f))
        }
        graficoCard.addView(seletorSemanas, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        // COLUNAS VERTICAIS DOS 7 DIAS
        val colunasDias = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }

        for (i in 0..6) {
            val valores = dadosSemana[i]
            val valEntregue = valores["Entregue"] ?: 0.0

            val coluna = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }

            coluna.addView(
                txt(
                    "%.1f".format(formato, valEntregue),
                    10f,
                    if (valEntregue > 0) cCyan else cMuted,
                    valEntregue > 0
                ).apply { setPadding(0, 0, 0, dp(4)) }
            )

            val alturaTrack = dp(86)
            val proporcao = if (maiorValor > 0) (valEntregue / maiorValor).toFloat().coerceIn(0f, 1f) else 0f
            val alturaBarra = if (valEntregue > 0) (alturaTrack * proporcao).toInt().coerceAtLeast(dp(12)) else 0

            val slot = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.BOTTOM
                background = neoPill(android.graphics.Color.parseColor("#0A1221"), cBorderSoft, 10)
                setPadding(dp(2), dp(2), dp(2), dp(2))
            }

            if (alturaBarra > 0) {
                val barraGrad = View(this).apply {
                    background = android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(cCyan, cGreen)
                    ).apply { cornerRadius = dp(8).toFloat() }
                }
                slot.addView(barraGrad, LinearLayout.LayoutParams(-1, alturaBarra))
            }

            coluna.addView(slot, LinearLayout.LayoutParams(dp(32), alturaTrack))
            coluna.addView(
                txt(diasSemana[i], 10f, if (valEntregue > 0) white else cMuted, valEntregue > 0).apply {
                    setPadding(0, dp(6), 0, 0)
                }
            )

            colunasDias.addView(coluna, LinearLayout.LayoutParams(0, -2, 1f))
        }

        graficoCard.addView(colunasDias, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        content.addView(graficoCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // ============================================================
        // POR AGENTE — CARTÕES HORIZONTAIS CLICÁVEIS
        // ============================================================
        val totalGeralEntregue = concluidos
            .filter { it.status.equals("Entregue", true) }
            .sumOf { it.megas.toDouble() } / 1024.0

        val agentesPainel = listOf(
            Triple("A1", "Este aparelho", "SIM 1"),
            Triple("A2", "Agente 2", "SIM 2")
        )

        val agentesCard = neoGlassCard(cBorderSoft, cCardTop, cCardBot, 16, 1)

        val topoAgentes = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topoAgentes.addView(
            txt("POR AGENTE", 11f, white, true).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
        )
        val btnLimparFiltro = TextView(this).apply {
            text = if (agenteSelecionado == "TODOS") "Todos ativos" else "Limpar filtro"
            textSize = 11f
            setTextColor(cCyan)
            background = neoPill(android.graphics.Color.parseColor("#0D2636"), cCyan, 12)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener {
                preferencias.edit()
                    .putString("painel_agente_selecionado", "TODOS")
                    .apply()
                navegarPara("Meta")
            }
        }
        topoAgentes.addView(btnLimparFiltro)
        agentesCard.addView(topoAgentes)

        val rowAgentes = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        agentesPainel.forEachIndexed { idx, (id, nome, _) ->
            val historicoAgente = concluidos.filter {
    val ag = it.agenteId.trim().uppercase().removePrefix("#")
    if (ag.isBlank()) id == "A1" else ag == id
}
            val entregasAg = historicoAgente.filter { it.status.equals("Entregue", true) }
            val gbAg = entregasAg.sumOf { it.megas.toDouble() } / 1024.0
            val sharePct = if (totalGeralEntregue > 0) {
                ((gbAg / totalGeralEntregue) * 100.0).toInt().coerceIn(0, 100)
            } else {
                0
            }
            val selecionado = agenteSelecionado == id

            val cartaoAgente = neoGlassCard(
                if (selecionado) cCyan else cBorderSoft,
                if (selecionado) android.graphics.Color.parseColor("#112938") else android.graphics.Color.parseColor("#0E1728"),
                cCardBot,
                14,
                if (selecionado) 2 else 1
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(10), dp(10), dp(10), dp(10))

                val barTop = View(this@MainActivity).apply {
                    background = neoPill(
                        if (selecionado) cCyan else cGreen,
                        if (selecionado) cCyan else cGreen,
                        4
                    )
                }
                addView(barTop, LinearLayout.LayoutParams(dp(32), dp(4)).apply { bottomMargin = dp(8) })

                addView(txt("#$id $nome", 11f, white, true))
                addView(
                    txt("%.2f GB".format(formato, gbAg), 15f, if (selecionado) cCyan else cGreen, true).apply {
                        setPadding(0, dp(4), 0, dp(2))
                    }
                )
                addView(txt("$sharePct% • ${entregasAg.size} envios", 10f, cMuted))

                setOnClickListener {
                    val proximoFiltro = if (selecionado) "TODOS" else id
                    preferencias.edit()
                        .putString("painel_agente_selecionado", proximoFiltro)
                        .apply()
                    navegarPara("Meta")
                }
            }

            rowAgentes.addView(
                cartaoAgente,
                LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (idx > 0) marginStart = dp(8)
                }
            )
        }

        agentesCard.addView(rowAgentes, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        content.addView(agentesCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        content.addView(
            txt(
                "Os indicadores são calculados a partir do histórico de transferências.",
                11f,
                cMuted
            )
        )
    }





    // ============================================================
    // 6. TELA FILA E EXECUTORES
    // ============================================================

    private fun telaFilaExecutores() {
        sincronizarExecutoresComEstado()

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val voltar = txt("‹", 28f, white, true).apply {
            setPadding(0, 0, dp(12), 0)
            setOnClickListener {
                navegarPara("Início")
            }
        }
        topBar.addView(voltar)

        val titulo = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(txt("Painel do Executor", 17f, white, true))
            addView(txt("Este aparelho · Painel local", 11f, lightBlue))
        }

        topBar.addView(
            titulo,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        topBar.addView(
            txt("▣", 20f, lightBlue, true).apply {
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setOnClickListener {
                    navegarPara("Tabela")
                }
            }
        )

        topBar.addView(
            txt("$", 20f, yellow, true).apply {
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setOnClickListener {
                    navegarPara("Pagamentos")
                }
            }
        )

        content.addView(topBar)

        val listaExecutoresContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val pesquisa = EditText(this).apply {
            hint = "⌕  Buscar por número ou nome do Agente..."
            setHintTextColor(lightBlue)
            setTextColor(white)
            textSize = 13f
            setSingleLine(true)
            setPadding(dp(16), 0, dp(12), 0)
            background = roundRect(cardDark, borderBlue, 28)
        }

        content.addView(
            pesquisa,
            LinearLayout.LayoutParams(-1, dp(46)).apply {
                topMargin = dp(14)
                bottomMargin = dp(12)
            }
        )

        val indicadores = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        fun indicador(valor: String, descricao: String, cor: Int): LinearLayout {
            return cardBox(cardDark, borderBlue).apply {
                gravity = Gravity.CENTER
                addView(txt(valor, 22f, cor, true))
                addView(txt(descricao, 10f, lightBlue))
            }
        }

        val online = executores.count { it.online }

        val cards = listOf(
            indicador("${online}/${executores.size}", "online", green),
            indicador("${if (pedidoEmCurso != null) 1 else 0}", "em curso", yellow),
            indicador("${filaEspera.size}", "em espera", cyan),
            indicador("0", "bloqueados", red)
        )

        cards.forEachIndexed { index, card ->
            indicadores.addView(
                card,
                LinearLayout.LayoutParams(0, dp(90), 1f).apply {
                    if (index != 0) leftMargin = dp(4)
                    if (index != 3) rightMargin = dp(4)
                }
            )
        }

        content.addView(indicadores)

        fun renderizarExecutores(filtro: String = "") {
            listaExecutoresContainer.removeAllViews()

            val termo = filtro.trim().lowercase(Locale.ROOT)

            val filtrados = executores.filter { agente ->
                termo.isBlank() ||
                    agente.nome.lowercase(Locale.ROOT).contains(termo) ||
                    agente.simTag.lowercase(Locale.ROOT).contains(termo)
            }

            if (filtrados.isEmpty()) {
                listaExecutoresContainer.addView(emptyStateCard("Nenhum agente encontrado."))
                return
            }

            val linhaCartoes = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.START
            }

            filtrados.forEachIndexed { idx, agente ->
                val onlineAgente = agente.online
                val corEstado = if (onlineAgente) green else yellow
                val fundoEstado = if (onlineAgente) greenBg else Color.rgb(55, 43, 12)

                val cardAgente = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = roundRect(
                        cardDark,
                        if (onlineAgente) Color.rgb(48, 150, 105) else borderBlue,
                        16
                    )
                }

                val topo = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                val badgeSigla = txt(agente.sigla, 13f, white, true).apply {
                    gravity = Gravity.CENTER
                    background = oval(
                        if (onlineAgente) Color.rgb(14, 72, 52)
                        else Color.rgb(45, 36, 14),
                        corEstado
                    )
                }

                val colTit = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(7), 0, 0, 0)

                    addView(txt(agente.nome, 12f, white, true).apply {
                        maxLines = 1
                    })

                    addView(txt("#${agente.id}", 10f, lightBlue))
                }

                topo.addView(
                    badgeSigla,
                    LinearLayout.LayoutParams(dp(34), dp(34))
                )

                topo.addView(
                    colTit,
                    LinearLayout.LayoutParams(0, -2, 1f)
                )

                cardAgente.addView(topo)

                val pillEstado = pillBadge(
                    if (onlineAgente) "● Online" else "● Offline",
                    corEstado,
                    fundoEstado,
                    Color.TRANSPARENT
                ).apply {
                    setPadding(dp(7), dp(2), dp(7), dp(2))
                }

                cardAgente.addView(
                    pillEstado,
                    LinearLayout.LayoutParams(-2, -2).apply {
                        topMargin = dp(6)
                    }
                )

                val separador = View(this).apply {
                    setBackgroundColor(borderBlue)
                }


                cardAgente.addView(
                    separador,
                    LinearLayout.LayoutParams(-1, dp(1)).apply {
                        topMargin = dp(10)
                        bottomMargin = dp(8)
                    }
                )

                cardAgente.addView(
                    txt("${agente.vendas}", 24f, corEstado, true)
                )

                val rodapeVendas = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                rodapeVendas.addView(
                    txt("vendas", 10f, lightBlue),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )

                rodapeVendas.addView(
                    txt("⌁", 17f, corEstado, true)
                )

                cardAgente.addView(
                    rodapeVendas,
                    LinearLayout.LayoutParams(-1, -2).apply {
                        topMargin = dp(2)
                    }
                )

                cardAgente.setOnClickListener {
                    agente.online = !agente.online

                    if (agente.id == 1) {
                        executorLocalAtivo = agente.online
                    }

                    preferencias.edit()
                        .putBoolean("executor_${agente.id}_online", agente.online)
                        .apply()

                    if (agente.id == 1 && agente.online) {
                        processarProximaFilaSePossivel()
                    }

                    navegarPara("Fila")
                }

                linhaCartoes.addView(
                    cardAgente,
                    LinearLayout.LayoutParams(dp(182), -2).apply {
                        if (idx > 0) leftMargin = dp(10)
                    }
                )
            }

            listaExecutoresContainer.addView(linhaCartoes)
        }

        content.addView(
            txt("💻  EXECUTORES", 11f, lightBlue, true).apply {
                setPadding(0, dp(12), 0, dp(6))
            }
        )
        renderizarExecutores("")
        content.addView(listaExecutoresContainer)

        pesquisa.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderizarExecutores(s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        content.addView(
            sectionHeaderWithTrash(
                "⌛  EM CURSO AGORA",
                if (pedidoEmCurso != null) 1 else 0
            ) {
                if (pedidoEmCurso != null) {
                    val num = pedidoEmCurso!!.numeroCliente
                    pedidoEmCurso = null
                    guardarPedidoEmCurso()
                    ussdPedidoPrefs.edit().putBoolean("ativo", false).apply()
                    Toast.makeText(this, "Ordem em curso ($num) removida.", Toast.LENGTH_SHORT).show()
                    processarProximaFilaSePossivel()
                    navegarPara("Fila")
                } else {
                    Toast.makeText(this, "Nenhuma ordem em curso.", Toast.LENGTH_SHORT).show()
                }
            }
        )

        val emCurso = cardBox(cardDark, green)

        if (pedidoEmCurso == null) {
            emCurso.addView(txt("Nenhuma ordem em curso.", 12f, lightBlue))
        } else {
            val linhaCurso = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val infoCurso = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(txt("${pedidoEmCurso!!.numeroCliente} · ${pedidoEmCurso!!.megas} MB", 13f, white, true))
                addView(txt("Aguardando confirmação da operadora.", 11f, yellow))
            }

            val btnPararCurso = smallActionBtn("🔴 Parar", red) {
                val num = pedidoEmCurso!!.numeroCliente
                pedidoEmCurso = null
                guardarPedidoEmCurso()
                ussdPedidoPrefs.edit().putBoolean("ativo", false).apply()
                Toast.makeText(this, "Pedido $num interrompido.", Toast.LENGTH_SHORT).show()
                navegarPara("Fila")
            }

            linhaCurso.addView(infoCurso, LinearLayout.LayoutParams(0, -2, 1f))
            linhaCurso.addView(
                btnPararCurso,
                LinearLayout.LayoutParams(dp(74), dp(32)).apply { leftMargin = dp(8) }
            )
            emCurso.addView(linhaCurso)
        }

        content.addView(emCurso)
        content.addView(buildFilaEsperaSection())
        content.addView(buildHistoricoRecenteSection())
    }

    private fun buildFilaEsperaSection(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL

            addView(
                sectionHeaderWithTrash(
                    "⌛  FILA DE ESPERA",
                    filaEspera.size
                ) {
                    if (filaEspera.isNotEmpty()) {
                        val qtd = filaEspera.size
                        filaEspera.clear()
                        guardarFila()
                        Toast.makeText(
                            this@MainActivity,
                            "Fila limpa ($qtd removido(s)).",
                            Toast.LENGTH_SHORT
                        ).show()
                        navegarPara("Fila")
                    } else {
                        Toast.makeText(
                            this@MainActivity,
                            "A fila já está vazia.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            )

            if (filaEspera.isEmpty()) {
                addView(emptyStateCard("Sem pedidos à espera de Agente livre."))
            } else {
                filaEspera.forEachIndexed { index, pedido ->
                    addView(buildPedidoFilaCard(index, pedido))
                }
            }
        }
    }

    private fun buildPedidoFilaCard(index: Int, pedido: PedidoFila): LinearLayout {
        return cardBox(cardDark, yellow).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL

            val infoPedido = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(txt("${index + 1}.  ${pedido.numeroCliente}", 13f, white, true))
                addView(txt("${pedido.megas} MB · ${pedido.hora}", 11f, lightBlue))
            }

            val btnInterromperPedido = smallActionBtn("🟡", red) {
                filaEspera.removeAll { it.id == pedido.id }
                guardarFila()
                Toast.makeText(
                    this@MainActivity,
                    "Pedido ${pedido.numeroCliente} interrompido.",
                    Toast.LENGTH_SHORT
                ).show()
                navegarPara("Fila")
            }

            addView(infoPedido, LinearLayout.LayoutParams(0, -2, 1f))
            addView(
                btnInterromperPedido,
                LinearLayout.LayoutParams(dp(38), dp(32)).apply { leftMargin = dp(8) }
            )
        }
    }

    private fun buildHistoricoRecenteSection(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL

            addView(
                sectionHeaderWithTrash(
                    "▤  HISTÓRICO RECENTE",
                    concluidos.size
                ) {
                    if (concluidos.isNotEmpty()) {
                        concluidos.clear()
                        guardarHistoricoTransferencias()
                        Toast.makeText(
                            this@MainActivity,
                            "Histórico recente limpo.",
                            Toast.LENGTH_SHORT
                        ).show()
                        navegarPara("Fila")
                    } else {
                        Toast.makeText(
                            this@MainActivity,
                            "Não há histórico para limpar.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            )

            val recentes = concluidos.take(5)
            if (recentes.isEmpty()) {
                addView(emptyStateCard("Ainda não há transferências."))
            } else {
                recentes.forEach { addView(buildTransacaoRow(it)) }
            }
        }
    }

    private fun emptyStateCard(mensagem: String): LinearLayout {
        return cardBox(cardDark, borderBlue).apply {
            addView(txt(mensagem, 12f, lightBlue))
        }
    }


        private fun abrirDialogOrdemEnvioManual() {
        val dialog = android.app.Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))

        // Lê os pacotes reais da tua tabela ("preco:mb;preco:mb")
        val pacotesReais = mutableListOf<Pair<Int, Int>>()
        val dadosGuardados = preferencias.getString("tabela_pacotes", "") ?: ""
        if (dadosGuardados.isNotBlank()) {
            dadosGuardados.split(";").forEach { item ->
                val partes = item.split(":")
                if (partes.size >= 2) {
                    val preco = partes[0].toIntOrNull()
                    val mb = partes[1].toIntOrNull()
                    if (preco != null && mb != null && preco > 0 && mb > 0) {
                        pacotesReais.add(preco to mb)
                    }
                }
            }
        }
        pacotesReais.sortBy { it.first }

        var precoSelecionado = pacotesReais.firstOrNull()?.first ?: 3
        var mbSelecionado = pacotesReais.firstOrNull()?.second ?: 100

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(cardDark, borderBlue, 20)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        // Cabeçalho
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tituloBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(txt("➤  Ordem do envio manual", 16f, white, true))
            addView(txt("Preencha os dados para registar um pedido.", 11f, lightBlue))
        }
        val btnFechar = txt("✕", 16f, lightBlue, true).apply {
            setPadding(dp(12), dp(6), dp(6), dp(6))
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(tituloBox, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(btnFechar)
        root.addView(header)

        // Rótulo Pacotes Rápidos
        root.addView(txt("PACOTES RÁPIDOS", 10f, lightBlue, true).apply {
            setPadding(0, dp(14), 0, dp(6))
        })

        // Cartão rápido + Seta "›"
        val rapidoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val rapidoCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = roundRect(Color.BLACK, green, 12)
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val txtMbRapido = txt("$mbSelecionado MB", 13f, green, true)
        val txtPrecoRapido = txt("$precoSelecionado MT", 11f, lightBlue)
        rapidoCard.addView(txtMbRapido)
        rapidoCard.addView(txtPrecoRapido)

        val btnSetaPacotes = txt("›", 24f, white, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        rapidoRow.addView(rapidoCard)
        rapidoRow.addView(btnSetaPacotes)
        root.addView(rapidoRow)

        // Grelha expansível de 4 colunas com os pacotes reais da Tabela
        val painelPacotes = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(10), 0, dp(4))
        }

        val megasCampo = EditText(this).apply {
            hint = "Megabytes (MB)"
            setText(mbSelecionado.toString())
            setTextColor(white)
            setHintTextColor(lightBlue)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            background = roundRect(Color.BLACK, borderBlue, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        fun renderGradePacotes() {
            painelPacotes.removeAllViews()

            if (pacotesReais.isEmpty()) {
                val aviso = cardBox(Color.BLACK, yellow).apply {
                    addView(txt("A tua tabela ainda está vazia.", 12f, yellow, true))
                    addView(txt("Toca aqui para abrir a Tabela e adicionar pacotes.", 11f, lightBlue))
                    setOnClickListener {
                        dialog.dismiss()
                        navegarPara("Tabela")
                    }
                }
                painelPacotes.addView(aviso)
                return
            }

            val scrollGrade = android.widget.ScrollView(this).apply {
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                    // Limita a altura se houver muitos pacotes
                }
            }
            val gradeContainer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }

            pacotesReais.chunked(4).forEach { linhaItens ->
                val linha = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, dp(6))
                }
                for (i in 0 until 4) {
                    if (i < linhaItens.size) {
                        val (preco, mb) = linhaItens[i]
                        val ativo = (preco == precoSelecionado && mb == mbSelecionado)
                        val card = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER
                            background = roundRect(
                                cardNavy,
                                if (ativo) green else borderBlue,
                                10
                            )
                            setPadding(dp(4), dp(8), dp(4), dp(8))
                            addView(txt("${mb}MB", 11f, white, true))
                            addView(txt("$preco MT", 10f, green))
                            setOnClickListener {
                                precoSelecionado = preco
                                mbSelecionado = mb
                                txtMbRapido.text = "$mb MB"
                                txtPrecoRapido.text = "$preco MT"
                                megasCampo.setText(mb.toString())
                                painelPacotes.visibility = View.GONE
                                renderGradePacotes()
                            }
                        }
                        linha.addView(card, LinearLayout.LayoutParams(0, -2, 1f).apply {
                            if (i < 3) rightMargin = dp(6)
                        })
                    } else {
                        linha.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                    }
                }
                gradeContainer.addView(linha)
            }

            scrollGrade.addView(gradeContainer)
            painelPacotes.addView(
                scrollGrade,
                LinearLayout.LayoutParams(-1, if (pacotesReais.size > 16) dp(180) else -2)
            )
        }

        renderGradePacotes()
        root.addView(painelPacotes)

        val togglePacotes = View.OnClickListener {
            painelPacotes.visibility =
                if (painelPacotes.visibility == View.VISIBLE) View.GONE
                else View.VISIBLE
        }
        btnSetaPacotes.setOnClickListener(togglePacotes)
        rapidoCard.setOnClickListener(togglePacotes)

        // Campo Número do cliente
        val numeroCampo = EditText(this).apply {
            hint = "Número do cliente (ex: 841234567)"
            setTextColor(white)
            setHintTextColor(lightBlue)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_PHONE
            isSingleLine = true
            background = roundRect(Color.BLACK, borderBlue, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        root.addView(numeroCampo, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(12)
            bottomMargin = dp(8)
        })

        // Campo Megabytes
        root.addView(megasCampo, LinearLayout.LayoutParams(-1, -2))
        root.addView(txt("Entre 100MB a 10240MB (10GB).", 10f, lightBlue).apply {
            setPadding(dp(4), dp(6), 0, dp(12))
        })

        // Botão Despachar
        val btnDespachar = smallActionBtn("➤  Despachar para um Agente", green) {
            val numero = numeroCampo.text.toString().trim()
            val megas = megasCampo.text.toString().trim().toIntOrNull()

            if (numero.isEmpty()) {
                Toast.makeText(this, "Introduza o número do cliente.", Toast.LENGTH_SHORT).show()
            } else if (numero.length < 9) {
                Toast.makeText(this, "Verifique o número do cliente.", Toast.LENGTH_SHORT).show()
            } else if (megas == null || megas < 100) {
                Toast.makeText(this, "O mínimo é 100 MB.", Toast.LENGTH_SHORT).show()
            } else {
                val numeroLimpo = normalizarNumeroMocambique(numero)
                val hora = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                val novoPedido = PedidoFila(
                    id = System.currentTimeMillis().toString(),
                    numeroCliente = numeroLimpo,
                    megas = megas,
                    hora = hora
                )

                if (prefsSmsSync.getBoolean("enviar_dados_auto", false)) {
                    enviarSmsSync("NGSYNC|SEND|${novoPedido.id}|${novoPedido.numeroCliente}|${novoPedido.megas}|$simSelecionado")
                }

                carregarFila()
                filaEspera.add(novoPedido)
                guardarFila()
                processarProximaFilaSePossivel()
                Toast.makeText(this, "Ordem registada ($numeroLimpo · ${megas}MB).", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
        }
        root.addView(btnDespachar, LinearLayout.LayoutParams(-1, dp(44)))

                // Secção inferior: Envios ordenado opcionalmente (com Priorizar / Cancelar)
        val filaHeader = txt(
            "⌛  ENVIOS ORDENADO OPCIONALMENTE  (${filaEspera.size})",
            10f,
            lightBlue,
            true
        ).apply {
            setPadding(0, dp(14), 0, dp(6))
        }
        root.addView(filaHeader)

        val infoBox = cardBox(Color.BLACK, borderBlue)
        root.addView(infoBox)

        fun atualizarSecaoFilaDialog() {
            filaHeader.text = "⌛  ENVIOS ORDENADO OPCIONALMENTE  (${filaEspera.size})"
            infoBox.removeAllViews()

            if (pedidoEmCurso != null) {
                val p = pedidoEmCurso!!
                infoBox.addView(
                    txt("● Em curso: ${p.numeroCliente} · ${p.megas} MB", 11f, green, true).apply {
                        setPadding(0, 0, 0, if (filaEspera.isNotEmpty()) dp(8) else 0)
                    }
                )
            }

            if (filaEspera.isEmpty() && pedidoEmCurso == null) {
                infoBox.addView(txt("Nenhuma ordem em curso.", 12f, lightBlue))
                return
            }

            // Mostra os 2 primeiros pedidos pendentes com ações rápidas
            filaEspera.take(2).forEachIndexed { idx, pedido ->
                val itemRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = roundRect(cardNavy, borderBlue, 10)
                    setPadding(dp(10), dp(8), dp(8), dp(8))
                }

                val textoCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(txt("#${idx + 1} · ${pedido.numeroCliente}", 12f, white, true))
                    addView(txt("${pedido.megas} MB · ${pedido.hora}", 10f, lightBlue))
                }
                itemRow.addView(textoCol, LinearLayout.LayoutParams(0, -2, 1f))

                // Botão Priorizar (só aparece se não for já o primeiro)
                if (idx > 0) {
                    itemRow.addView(
                        txt("▲", 13f, green, true).apply {
                            setPadding(dp(10), dp(6), dp(10), dp(6))
                            setOnClickListener {
                                filaEspera.remove(pedido)
                                filaEspera.add(0, pedido)
                                guardarFila()
                                atualizarSecaoFilaDialog()
                                Toast.makeText(
                                    this@MainActivity,
                                    "Pedido ${pedido.numeroCliente} priorizado!",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    )
                }

                // Botão Cancelar
                itemRow.addView(
                    txt("✕", 13f, red, true).apply {
                        setPadding(dp(10), dp(6), dp(6), dp(6))
                        setOnClickListener {
                            filaEspera.remove(pedido)
                            guardarFila()
                            atualizarSecaoFilaDialog()
                            Toast.makeText(
                                this@MainActivity,
                                "Pedido ${pedido.numeroCliente} cancelado.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                )

                infoBox.addView(
                    itemRow,
                    LinearLayout.LayoutParams(-1, -2).apply {
                        if (idx < minOf(2, filaEspera.size) - 1) bottomMargin = dp(6)
                    }
                )
            }

            if (filaEspera.size > 2) {
                infoBox.addView(
                    txt("+ ${filaEspera.size - 2} pedido(s) na fila", 10f, lightBlue).apply {
                        setPadding(0, dp(6), 0, 0)
                    }
                )
            }
        }

        atualizarSecaoFilaDialog()

        dialog.setContentView(root)
        dialog.window?.apply {
            setLayout(
                (resources.displayMetrics.widthPixels * 0.94).toInt(),
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setGravity(Gravity.BOTTOM)
        }
        dialog.show()
    }

    // ============================================================
    // 7. TELA DE HISTÓRICO
    // ============================================================
        private fun telaConcluidos() {
        content.addView(txt("Conclusão", 19f, white, true))

        content.addView(
            txt("Histórico de transferências", 12f, lightBlue).apply {
                setPadding(0, 0, 0, dp(14))
            }
        )

        val filtros = listOf("Todos", "Entregue", "Falhou", "Incerto")
        val filtrosRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        filtros.forEach { filtro ->
            val selecionado = filtroConclusao == filtro

            val btn = TextView(this).apply {
                text = filtro
                textSize = 10f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(if (selecionado) cyan else lightBlue)
                background = roundRect(
                    if (selecionado) Color.rgb(8, 38, 68) else cardDark,
                    if (selecionado) cyan else borderBlue,
                    12
                )
                setOnClickListener {
                    filtroConclusao = filtro
                    navegarPara("Concluídos")
                }
            }

            filtrosRow.addView(
                btn,
                LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (filtro != "Todos") leftMargin = dp(3)
                    if (filtro != "Incerto") rightMargin = dp(3)
                }
            )
        }

        content.addView(
            filtrosRow,
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) }
        )

        val lista = when (filtroConclusao) {
            "Todos" -> concluidos.toList()
            "Entregue" -> concluidos.filter { it.status == "Entregue" }
            "Falhou" -> concluidos.filter { it.status == "Falhou" }
            "Incerto" -> concluidos.filter { it.status == "Incerto" }
            else -> concluidos.toList()
        }

        val total = lista.size

        content.addView(
            txt("$total REGISTOS", 12f, cyan, true).apply {
                setPadding(0, 0, 0, dp(10))
            }
        )

        val listaBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        var limiteVisivel = 30

        fun renderizarListaConcluidos() {
            listaBox.removeAllViews()

            lista.take(limiteVisivel).forEach {
                listaBox.addView(buildTransacaoRow(it))
            }

            val restantes = lista.size - limiteVisivel
            if (restantes > 0) {
                val btnMostrarMais = TextView(this).apply {
                    text = "Mostrar mais ($restantes restantes)"
                    textSize = 13f
                    setTextColor(cyan)
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    background = roundRect(cardDark, cyan, 12)
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    setOnClickListener {
                        limiteVisivel += 30
                        renderizarListaConcluidos()
                    }
                }
                listaBox.addView(
                    btnMostrarMais,
                    LinearLayout.LayoutParams(-1, -2).apply {
                        topMargin = dp(8)
                        bottomMargin = dp(10)
                    }
                )
            }
        }

        if (total == 0) {
            content.addView(
                cardBox(cardDark, borderBlue).apply {
                    addView(txt("Não existem registos nesta categoria.", 13f, lightBlue))
                }
            )
        } else {
            content.addView(listaBox)
            renderizarListaConcluidos()
        }
    }

    // ============================================================
    // SOLICITAR CONSULTA REAL DO SIM
    // ============================================================

    private fun solicitarConsultaSim(
        sim: Int,
        tipo: String
    ) {
        if (!acessibilidadeAtiva()) {
            Toast.makeText(
                this,
                "Ativa primeiro o serviço de acessibilidade.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val intentConsulta = Intent(
            this,
            FilaExecutorService::class.java
        ).apply {
            action = FilaExecutorService.ACTION_CONSULTAR_SIM
            putExtra(FilaExecutorService.EXTRA_SIM, sim)
            putExtra(
                FilaExecutorService.EXTRA_TIPO_CONSULTA,
                tipo
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intentConsulta)
        } else {
            startService(intentConsulta)
        }

        Toast.makeText(
            this,
            "A consultar $tipo do SIM $sim...",
            Toast.LENGTH_SHORT
        ).show()
    }

    // ============================================================
    // 8. TELA DE GESTÃO DOS SIMs
    // ============================================================

    
        private fun telaSims() {
        val limiteAtual = limiteDiarioSim
        val simAtivo = simSelecionado.coerceIn(1, 2)
        val outroSim = if (simAtivo == 1) 2 else 1

        val usadosAtivo = if (simAtivo == 1) sim1Usados else sim2Usados
        val outrosUsados = if (outroSim == 1) sim1Usados else sim2Usados
        val restantesAtivo = (limiteAtual - usadosAtivo).coerceAtLeast(0)
        val restantesOutro = (limiteAtual - outrosUsados).coerceAtLeast(0)

        val consultaPrefs = getSharedPreferences(
            "nguiraze_sim_consultas",
            MODE_PRIVATE
        )

        val cCardTop = Color.parseColor("#121D33")
        val cCardBot = Color.parseColor("#0B1322")
        val cBorderSoft = Color.parseColor("#1E3152")
        val cCyan = Color.parseColor("#16E0BD")
        val cGreen = Color.parseColor("#10B981")
        val cRed = Color.parseColor("#EF4444")
        val cMuted = Color.parseColor("#8FA3BF")

        // ========================================================
        // CABEÇALHO COM BOTÃO RECUAR (‹)
        // ========================================================
        val headerSims = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(12))
        }

        val btnVoltarSims = TextView(this).apply {
            text = "‹"
            textSize = 26f
            setTextColor(white)
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(2), dp(14), dp(4))
            setOnClickListener {
                navegarPara("Início")
            }
        }
        headerSims.addView(btnVoltarSims)

        val colTituloSims = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        colTituloSims.addView(txt("Gestão de Cartões SIM", 17f, white, true))
        colTituloSims.addView(txt("Dual-SIM • Saldo de dados e limites", 11.5f, cMuted))
        headerSims.addView(colTituloSims)

        content.addView(headerSims)

        // ========================================================
        // HELPER VISUAL UNIFICADO (MANTENDO TODA A LÓGICA REAL)
        // ========================================================
        fun criarPainelSimNeoGlass(
            subId: Int,
            isAtivo: Boolean,
            usados: Int,
            restantes: Int
        ): LinearLayout {
            val numSim = obterNumeroSim(subId)
            val opSim = obterOperadoraSim(subId)
            val saldoManual = obterSaldoSim(subId)
            val mbSim = consultaPrefs.getInt("mb_sim_$subId", 0)
            val gbSim = consultaPrefs.getFloat("gb_sim_$subId", 0f)
            val temNumero = numSim.isNotBlank()

            val strokeCard = if (isAtivo) cGreen else cBorderSoft
            val topCard = if (isAtivo) Color.parseColor("#0B241D") else cCardTop
            val botCard = if (isAtivo) Color.parseColor("#081412") else cCardBot

            return neoGlassCard(strokeCard, topCard, botCard, 18, 1).apply {
                // 1. TOPO DO CARTÃO
                val topo = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                if (isAtivo) {
                    topo.addView(
                        txt("Sub ID: $subId • ATIVO", 11.5f, cGreen, true).apply {
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        }
                    )
                    val dotAtivo = View(this@MainActivity).apply {
                        background = neoPill(cGreen, cGreen, 8)
                    }
                    topo.addView(dotAtivo, LinearLayout.LayoutParams(dp(9), dp(9)))
                } else {
                    val btnUsar = TextView(this@MainActivity).apply {
                        text = "✓ Usar"
                        textSize = 12f
                        setTextColor(Color.parseColor("#041711"))
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        background = neoPill(cGreen, cGreen, 14)
                        setPadding(dp(16), dp(6), dp(16), dp(6))
                        setOnClickListener {
                            simSelecionado = outroSim
                            guardarContadores()

                            val intentManual = Intent(this@MainActivity, FilaExecutorService::class.java).apply {
                                action = FilaExecutorService.ACTION_DEFINIR_SIM_MANUAL
                                putExtra(FilaExecutorService.EXTRA_SIM, outroSim)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                startForegroundService(intentManual)
                            } else {
                                startService(intentManual)
                            }

                            navegarPara("SIMs")
                        }
                    }
                    topo.addView(btnUsar)
                    topo.addView(View(this@MainActivity), LinearLayout.LayoutParams(0, dp(1), 1f))
                    topo.addView(txt("Sub ID: $subId", 11.5f, cMuted, true))
                }
                addView(topo, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

                // 2. FAIXA SUPERIOR: NÚMERO + OPERADORA + BOTÃO ACTUALIZAR
                val corCaixaNum = if (temNumero) cGreen else cRed
                val fundoCaixaNum = if (temNumero) Color.parseColor("#0F3126") else Color.parseColor("#2A1219")

                val faixaNumero = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = neoPill(fundoCaixaNum, corCaixaNum, 12)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }

                faixaNumero.addView(
                    txt("📞", 15f, corCaixaNum, true).apply {
                        setPadding(0, 0, dp(10), 0)
                    }
                )

                val colNum = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
                colNum.addView(
                    txt(
                        if (temNumero) numSim else "Definir número do SIM $subId",
                        15f,
                        white,
                        true
                    )
                )
                val badgeOp = TextView(this@MainActivity).apply {
                    text = opSim
                    textSize = 10f
                    setTextColor(corCaixaNum)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    background = neoPill(Color.parseColor("#081513"), corCaixaNum, 6)
                    setPadding(dp(8), dp(2), dp(8), dp(2))
                }
                colNum.addView(
                    badgeOp,
                    LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) }
                )
                faixaNumero.addView(colNum)

                val btnActualizar = TextView(this@MainActivity).apply {
                    text = "↻ Actualizar"
                    textSize = 12f
                    setTextColor(white)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    background = neoPill(Color.parseColor("#112132"), cBorderSoft, 14)
                    setPadding(dp(12), dp(7), dp(12), dp(7))
                    setOnClickListener {
                        solicitarConsultaSim(subId, "numero")
                    }
                }
                faixaNumero.addView(btnActualizar)
                addView(faixaNumero)

                // 3. FAIXA INFERIOR: SALDO DE DADOS (MB) + BOTÃO CONSULTAR
                val faixaSaldo = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = neoPill(Color.parseColor("#0A1320"), cBorderSoft, 12)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }

                val colSaldo = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    setOnClickListener {
                        abrirDialogoEditarTexto(
                            "Saldo / Nota do SIM $subId",
                            "Ex: 500 MB ou 25 MT",
                            saldoManual,
                            InputType.TYPE_CLASS_TEXT
                        ) { novoSaldo ->
                            guardarSaldoSim(subId, novoSaldo)
                            navegarPara("SIMs")
                        }
                    }
                }

                val linhaValorMb = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                linhaValorMb.addView(txt("Saldo de dados: ", 12f, white, true))
                linhaValorMb.addView(
                    txt(
                        if (mbSim > 0) "%,d MB".format(Locale.US, mbSim) else "Ainda não consultada",
                        12.5f,
                        cCyan,
                        true
                    )
                )
                colSaldo.addView(linhaValorMb)

                val subInfoTexto = buildString {
                    if (mbSim > 0) {
                        append(String.format(Locale.US, "%.2f GB", gbSim))
                        if (saldoManual.isNotBlank()) append("  •  $saldoManual")
                    } else if (saldoManual.isNotBlank()) {
                        append("Saldo: $saldoManual")
                    } else {
                        append("Toque para editar ou consultar")
                    }
                    append("  •  $usados/$limiteAtual hoje")
                }
                colSaldo.addView(
                    txt(subInfoTexto, 10.5f, cMuted).apply {
                        setPadding(0, dp(3), 0, 0)
                    }
                )
                faixaSaldo.addView(colSaldo)

                val btnConsultar = TextView(this@MainActivity).apply {
                    text = "↻ Consultar"
                    textSize = 12f
                    setTextColor(cCyan)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    background = neoPill(Color.parseColor("#0D2636"), cCyan, 14)
                    setPadding(dp(12), dp(7), dp(12), dp(7))
                    setOnClickListener {
                        solicitarConsultaSim(subId, "megas")
                    }
                }
                faixaSaldo.addView(btnConsultar)

                addView(
                    faixaSaldo,
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
                )
            }
        }

        // ========================================================
        // CARTÃO 1: SIM ATIVO
        // ========================================================
        content.addView(
            criarPainelSimNeoGlass(
                subId = simAtivo,
                isAtivo = true,
                usados = usadosAtivo,
                restantes = restantesAtivo
            ),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        )

        // ========================================================
        // CABEÇALHO OUTROS CARTÕES + DUAL-SIM
        // ========================================================
        val cabOutros = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), dp(8))
        }
        cabOutros.addView(
            txt("OUTROS CARTÕES", 12f, white, true).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
        )
        cabOutros.addView(txt("Dual-SIM", 11.5f, cMuted))
        content.addView(cabOutros)

        // ========================================================
        // CARTÃO 2: OUTRO SIM (MESMO LAYOUT NEO-GLASS)
        // ========================================================
        content.addView(
            criarPainelSimNeoGlass(
                subId = outroSim,
                isAtivo = false,
                usados = outrosUsados,
                restantes = restantesOutro
            ),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        )

        // ========================================================
        // SOBRA AUTOMÁTICA DE MEGAS (LÓGICA INTACTA)
        // ========================================================
        val sobraAtiva = preferencias.getBoolean("sobra_auto_ativa", false)
        val sobraNumero = preferencias.getString("sobra_auto_numero", "") ?: ""

        val sobraCard = neoGlassCard(cBorderSoft, cCardTop, cCardBot, 16, 1)
        val topoSobra = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val colSobra = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(txt("Sobra automática de megas", 14f, white, true))
            addView(
                txt(
                    "Opcional envia o saldo que sobrar no dia para um número fixo, em vez de perder",
                    11f,
                    cMuted
                )
            )
        }
        topoSobra.addView(colSobra, LinearLayout.LayoutParams(0, -2, 1f))
        topoSobra.addView(Switch(this).apply {
            isChecked = sobraAtiva
            setOnCheckedChangeListener { _, marcado ->
                preferencias.edit().putBoolean("sobra_auto_ativa", marcado).apply()
            }
        })
        sobraCard.addView(topoSobra)

        val campoSobraNum = EditText(this).apply {
            hint = "Número de destino da sobra (ex: 84xxxxxxx)"
            setText(sobraNumero)
            setTextColor(white)
            setHintTextColor(cMuted)
            textSize = 13f
            inputType = InputType.TYPE_CLASS_PHONE
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = neoPill(Color.parseColor("#070D18"), cBorderSoft, 10)
        }
        sobraCard.addView(
            campoSobraNum,
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        )
        sobraCard.addView(
            TextView(this).apply {
                text = "Guardar número da sobra"
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(cCyan)
                setTypeface(null, android.graphics.Typeface.BOLD)
                background = neoPill(Color.parseColor("#0D2636"), cCyan, 10)
                setPadding(0, dp(10), 0, dp(10))
                setOnClickListener {
                    preferencias.edit()
                        .putString("sobra_auto_numero", campoSobraNum.text.toString().trim())
                        .apply()
                    Toast.makeText(this@MainActivity, "Número da sobra guardado.", Toast.LENGTH_SHORT).show()
                }
            },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
        )
        content.addView(sobraCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // ========================================================
        // LIMITE DIÁRIO POR SIM (LÓGICA INTACTA)
        // ========================================================
        val limiteCard = neoGlassCard(cBorderSoft, cCardTop, cCardBot, 16, 1)
        limiteCard.addView(txt("Limite diário por SIM", 14f, white, true))
        limiteCard.addView(
            txt(
                "10 por omissão (o normal em Moçambique) muda só se souberes que o teu é diferente.",
                11f,
                cMuted
            ).apply {
                setPadding(0, dp(2), 0, dp(10))
            }
        )

        val linhaLimite = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val campoLimite = EditText(this).apply {
            setText(limiteAtual.toString())
            setTextColor(white)
            textSize = 15f
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_CLASS_NUMBER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = neoPill(Color.parseColor("#070D18"), cBorderSoft, 10)
        }

        linhaLimite.addView(campoLimite, LinearLayout.LayoutParams(dp(64), -2))
        linhaLimite.addView(
            txt("transferências/dia", 12f, cMuted).apply {
                setPadding(dp(10), 0, dp(10), 0)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        linhaLimite.addView(
            TextView(this).apply {
                text = "Guardar"
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(cGreen)
                setTypeface(null, android.graphics.Typeface.BOLD)
                background = neoPill(Color.parseColor("#0D261E"), cGreen, 10)
                setPadding(dp(18), dp(9), dp(18), dp(9))
                setOnClickListener {
                    val novoLimite = campoLimite.text.toString().trim().toIntOrNull()
                    if (novoLimite == null || novoLimite !in 1..100) {
                        Toast.makeText(this@MainActivity, "Introduz um limite entre 1 e 100.", Toast.LENGTH_SHORT).show()
                    } else {
                        limiteDiarioSim = novoLimite
                        Toast.makeText(this@MainActivity, "Limite diário atualizado para $novoLimite.", Toast.LENGTH_SHORT).show()
                        navegarPara("SIMs")
                    }
                }
            }
        )
        limiteCard.addView(linhaLimite)
        content.addView(limiteCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // ========================================================
        // DIAGNÓSTICO AVANÇADO (LÓGICA INTACTA)
        // ========================================================
        val diagCard = neoGlassCard(cBorderSoft, cCardTop, cCardBot, 16, 1)
        var diagExpandido = false

        val cabDiag = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        cabDiag.addView(
            txt("⌕  Diagnóstico avançado", 14f, white, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        val setaDiag = txt("⌄", 18f, cMuted, true)
        cabDiag.addView(setaDiag)
        diagCard.addView(cabDiag)

        val corpoDiag = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(10), 0, 0)
        }

        val ultimaLeitura = ussdDebugPrefs.getString(
            "ultima_leitura",
            "Ainda não foi capturado nenhum texto USSD."
        ) ?: "Sem leitura"
        val ultimaJanela = ussdDebugPrefs.getString("ultima_janela", "Nenhuma janela detectada") ?: "Desconhecida"
        val ultimoErroUssd = ussdDebugPrefs.getString("ultimo_erro_ussd", "Nenhum erro registado") ?: "Nenhum erro registado"

        corpoDiag.addView(
            txt(
                if (acessibilidadeAtiva()) "● Acessibilidade ativada" else "● Acessibilidade desligada",
                12f,
                if (acessibilidadeAtiva()) green else yellow,
                true
            )
        )
        corpoDiag.addView(txt("Janela: $ultimaJanela", 11f, cyan).apply { setPadding(0, dp(4), 0, dp(2)) })
        corpoDiag.addView(txt("Detalhe: $ultimoErroUssd", 11f, yellow).apply { setPadding(0, 0, 0, dp(4)) })
        corpoDiag.addView(txt(ultimaLeitura, 11f, cMuted))

        diagCard.addView(corpoDiag)
        cabDiag.setOnClickListener {
            diagExpandido = !diagExpandido
            corpoDiag.visibility = if (diagExpandido) View.VISIBLE else View.GONE
            setaDiag.text = if (diagExpandido) "⌃" else "⌄"
        }
        content.addView(diagCard)
    }
   
 
    // ============================================================
    // 9. CONFIGURAÇÕES
    // ============================================================

            private fun iconeConfigBadge(tipo: String, corIcone: Int, corFundo: Int): android.widget.ImageView {
        val iv = android.widget.ImageView(this)
        val size = dp(40)
        iv.layoutParams = LinearLayout.LayoutParams(size, size)
        iv.setPadding(dp(9), dp(9), dp(9), dp(9))
        iv.background = GradientDrawable().apply {
            setColor(corFundo)
            cornerRadius = dp(12).toFloat()
        }

        val bmp = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = corIcone
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 5.5f
            strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND
        }

        when (tipo) {
            "GEAR" -> {
                c.drawCircle(32f, 32f, 11f, p)
                for (i in 0 until 8) {
                    val ang = Math.toRadians(i * 45.0)
                    c.drawLine(
                        (32 + 15 * Math.cos(ang)).toFloat(), (32 + 15 * Math.sin(ang)).toFloat(),
                        (32 + 22 * Math.cos(ang)).toFloat(), (32 + 22 * Math.sin(ang)).toFloat(), p
                    )
                }
            }
            "CHECK" -> {
                c.drawCircle(32f, 32f, 22f, p)
                val path = android.graphics.Path().apply {
                    moveTo(21f, 33f)
                    lineTo(29f, 41f)
                    lineTo(44f, 24f)
                }
                c.drawPath(path, p)
            }
            "SPEED" -> {
                val arc = android.graphics.RectF(10f, 14f, 54f, 58f)
                c.drawArc(arc, 180f, 180f, false, p)
                c.drawLine(32f, 38f, 44f, 22f, p)
                c.drawCircle(32f, 38f, 4f, p)
            }
            "VOICE" -> {
                val cone = android.graphics.Path().apply {
                    moveTo(14f, 26f); lineTo(22f, 26f); lineTo(32f, 17f)
                    lineTo(32f, 47f); lineTo(22f, 38f); lineTo(14f, 38f); close()
                }
                c.drawPath(cone, p)
                c.drawArc(android.graphics.RectF(34f, 23f, 43f, 41f), -60f, 120f, false, p)
                c.drawArc(android.graphics.RectF(38f, 16f, 52f, 48f), -60f, 120f, false, p)
            }
            "SMS" -> {
                c.drawRoundRect(android.graphics.RectF(12f, 14f, 52f, 42f), 8f, 8f, p)
                val tail = android.graphics.Path().apply {
                    moveTo(22f, 42f); lineTo(18f, 51f); lineTo(31f, 42f)
                }
                c.drawPath(tail, p)
                c.drawLine(21f, 25f, 43f, 25f, p)
                c.drawLine(21f, 33f, 35f, 33f, p)
            }
            "EMOLA" -> {
                c.drawRoundRect(android.graphics.RectF(11f, 16f, 53f, 48f), 7f, 7f, p)
                val env = android.graphics.Path().apply {
                    moveTo(13f, 18f); lineTo(32f, 34f); lineTo(51f, 18f)
                }
                c.drawPath(env, p)
            }
        }
        iv.setImageBitmap(bmp)
        return iv
    }

    private fun telaConfig() {
        // Cabeçalho vermelho com engrenagem igual à referência
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(18))
            background = GradientDrawable().apply {
                setColor(cyan)
                cornerRadii = floatArrayOf(
                    0f, 0f, 0f, 0f,
                    dp(22).toFloat(), dp(22).toFloat(),
                    dp(22).toFloat(), dp(22).toFloat()
                )
            }
        }

        val gearBox = iconeConfigBadge("GEAR", white, Color.parseColor("#180808")).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#180808"))
            }
        }
        header.addView(gearBox)

        val headerTextos = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        headerTextos.addView(txt("Config", 20f, white, true))
        headerTextos.addView(txt("Configurações", 12f, Color.parseColor("#FEE2E2")))
        header.addView(headerTextos, LinearLayout.LayoutParams(0, -2, 1f))

        val headerParams = LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(14)
        }
        content.addView(header, headerParams)

        fun adicionarSecao(
            nome: String,
            estadoTexto: String,
            conteudo: LinearLayout,
            corEstado: Int = yellow,
            tipoIcone: String = "CHECK",
            corIcone: Int = green,
            corFundoIcone: Int = Color.parseColor("#122B22")
        ) {
            val cartao = cardBox(cardDark, borderBlue)
            var expandida = false

            val titulo = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            titulo.addView(iconeConfigBadge(tipoIcone, corIcone, corFundoIcone))

            val tituloTexto = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }

            tituloTexto.addView(txt(nome, 16f, white, true))
            tituloTexto.addView(txt(estadoTexto, 13f, corEstado))

            titulo.addView(tituloTexto, LinearLayout.LayoutParams(0, -2, 1f))

            val seta = txt("⌄", 22f, lightBlue, true)
            titulo.addView(seta)

            cartao.addView(titulo)

            val area = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(15), 0, 0)
            }

            area.addView(conteudo)
            cartao.addView(area)
            area.visibility = View.GONE

            titulo.setOnClickListener {
                expandida = !expandida
                area.visibility = if (expandida) View.VISIBLE else View.GONE
                seta.text = if (expandida) "⌃" else "⌄"
            }

            val parametros = LinearLayout.LayoutParams(-1, -2)
            parametros.bottomMargin = dp(10)
            content.addView(cartao, parametros)
        }

        // 1. Confirmação de transferências (Motor USSD e Meta diária removidos)
        val conteudoConfirmacao = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(txt("Confirmação de transferências", 15f, white, true))
            addView(
                txt(
                    "O aplicativo não deve marcar megas como entregues sem confirmação real da Vodacom.",
                    12f,
                    lightBlue
                )
            )
        }
        adicionarSecao(
            nome = "Confirmação de transferências",
            estadoTexto = "● Verificação de sucesso",
            conteudo = conteudoConfirmacao,
            corEstado = green,
            tipoIcone = "CHECK",
            corIcone = green,
            corFundoIcone = Color.parseColor("#122B22")
        )

  
// ============================================================
// DIAGNÓSTICO DE SINCRONIZAÇÃO
// ============================================================

val conteudoDiagnostico = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL

    val prefsDiagnostico = getSharedPreferences(
        "nguiraze_net_dados",
        Context.MODE_PRIVATE
    )

    // ========================================================
    // ESTATÍSTICAS FIREBASE
    // ========================================================

    val painelEstatisticas = LinearLayout(this@MainActivity).apply {
        orientation = LinearLayout.VERTICAL
    }

    val textoTotalHttp = txt("", 13f, white, true)
    val textoSucessos = txt("", 13f, green, true)
    val textoErros = txt("", 13f, red, true)
    val textoMediaTempo = txt("", 13f, cyan, true)

    painelEstatisticas.addView(textoTotalHttp)
    painelEstatisticas.addView(textoSucessos)
    painelEstatisticas.addView(textoErros)
    painelEstatisticas.addView(textoMediaTempo)

    addView(
        txt(
            "ESTATÍSTICAS DE COMUNICAÇÃO",
            14f,
            white,
            true
        )
    )

    addView(painelEstatisticas)

    val atualizarEstatisticas = object : Runnable {

        override fun run() {

            if (!painelEstatisticas.isAttachedToWindow) return

            val historicoAtualizado = try {
                org.json.JSONArray(
                    prefsDiagnostico.getString(
                        "sync_diagnostico_historico",
                        "[]"
                    ) ?: "[]"
                )
            } catch (e: Exception) {
                org.json.JSONArray()
            }

            var sucessos = 0
            var erros = 0
            var somaTempos = 0L

            for (i in 0 until historicoAtualizado.length()) {

                val item = historicoAtualizado.getJSONObject(i)

                val codigo = item.optInt("codigo", 0)
                val duracao = item.optLong("duracaoMs", 0L)

                if (codigo in 200..299) {
                    sucessos++
                } else {
                    erros++
                }

                somaTempos += duracao
            }

            val totalHttp = historicoAtualizado.length()

            val mediaTempo = if (totalHttp > 0) {
                somaTempos / totalHttp
            } else {
                0L
            }

            textoTotalHttp.text = "Total HTTP: $totalHttp"
            textoSucessos.text = "Sucessos: $sucessos"
            textoErros.text = "Erros: $erros"
            textoMediaTempo.text = "Tempo médio: ${mediaTempo}ms"

            painelEstatisticas.postDelayed(this, 5000)
        }
    }

    painelEstatisticas.post(atualizarEstatisticas)

    // ========================================================
    // ESTADO DA LIGAÇÃO
    // ========================================================

    val textoInternet = txt(
        "",
        13f,
        green,
        true
    )

    val textoSincronizacao = txt(
        "",
        13f,
        green
    )

    addView(
        View(this@MainActivity).apply {
            setBackgroundColor(borderBlue)
        },
        LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(12)
            bottomMargin = dp(12)
        }
    )

    addView(
        txt(
            "ESTADO DA LIGAÇÃO",
            14f,
            white,
            true
        )
    )

    addView(textoInternet)
    addView(textoSincronizacao)

    val atualizarEstado = object : Runnable {

        override fun run() {

            if (!textoInternet.isAttachedToWindow) return

            val gestorLigacao = getSystemService(
                Context.CONNECTIVITY_SERVICE
            ) as ConnectivityManager

            val redeAtiva = gestorLigacao.activeNetwork

            val capacidades =
                gestorLigacao.getNetworkCapabilities(redeAtiva)

            val temInternet =
                capacidades?.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_INTERNET
                ) == true &&
                capacidades.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_VALIDATED
                )

            val sincronizacaoAtiva =
                prefsDiagnostico.getBoolean(
                    "internet_sync_ativo",
                    true
                )

            textoInternet.text =
                if (temInternet) {
                    "● Internet disponível"
                } else {
                    "● Sem ligação à Internet"
                }

            textoInternet.setTextColor(
                if (temInternet) green else red
            )

            textoSincronizacao.text =
                if (sincronizacaoAtiva) {
                    "● Sincronização ativada"
                } else {
                    "● Sincronização desativada"
                }

            textoSincronizacao.setTextColor(
                if (sincronizacaoAtiva) green else yellow
            )

            textoInternet.postDelayed(this, 5000)
        }
    }

    textoInternet.post(atualizarEstado)

    // ========================================================
    // HISTÓRICO FIREBASE COM ATUALIZAÇÃO AUTOMÁTICA
    // ========================================================

    val historicoContainer = LinearLayout(this@MainActivity).apply {
        orientation = LinearLayout.VERTICAL
    }

    addView(
        View(this@MainActivity).apply {
            setBackgroundColor(borderBlue)
        },
        LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(12)
            bottomMargin = dp(12)
        }
    )

    addView(historicoContainer)

    val atualizarHistorico = object : Runnable {

        override fun run() {

            if (!historicoContainer.isAttachedToWindow) return

            val historicoAtualizado = try {
                org.json.JSONArray(
                    prefsDiagnostico.getString(
                        "sync_diagnostico_historico",
                        "[]"
                    ) ?: "[]"
                )
            } catch (e: Exception) {
                org.json.JSONArray()
            }

            historicoContainer.removeAllViews()

            historicoContainer.addView(
                txt(
                    "HISTÓRICO DE COMUNICAÇÃO FIREBASE",
                    13f,
                    cyan,
                    true
                )
            )

            historicoContainer.addView(
                txt(
                    "Registos guardados: ${historicoAtualizado.length()} / 20",
                    12f,
                    lightBlue
                )
            )

            if (historicoAtualizado.length() == 0) {

                historicoContainer.addView(
                    txt(
                        "Ainda não existem registos de sincronização.",
                        13f,
                        yellow
                    )
                )

            } else {

                for (i in historicoAtualizado.length() - 1 downTo 0) {

                    val item = historicoAtualizado.getJSONObject(i)

                    val metodo = item.optString("metodo", "?")
                    val codigo = item.optInt("codigo", 0)
                    val duracao = item.optLong("duracaoMs", 0L)
                    val dataHora = item.optLong("dataHora", 0L)

                    val data = java.text.SimpleDateFormat(
                        "dd/MM HH:mm:ss",
                        java.util.Locale.getDefault()
                    ).format(java.util.Date(dataHora))

                    val cor = if (codigo in 200..299) green else red

                    historicoContainer.addView(
                        txt(
                            "$metodo | HTTP $codigo | ${duracao}ms",
                            14f,
                            cor,
                            true
                        )
                    )

                    historicoContainer.addView(
                        txt(
                            data,
                            11f,
                            lightBlue
                        )
                    )

                    historicoContainer.addView(
                        View(this@MainActivity).apply {
                            setBackgroundColor(borderBlue)
                        },
                        LinearLayout.LayoutParams(-1, dp(1)).apply {
                            topMargin = dp(7)
                            bottomMargin = dp(7)
                        }
                    )
                }
            }

            historicoContainer.postDelayed(this, 5000)
        }
    }

    historicoContainer.post(atualizarHistorico)

}

adicionarSecao(
    nome = "Diagnóstico de Sincronização",
    estadoTexto = "● Monitorização Firebase",
    conteudo = conteudoDiagnostico,
    corEstado = cyan,
    tipoIcone = "GEAR",
    corIcone = cyan,
    corFundoIcone = Color.parseColor("#10243A")
)      
        // ============================================================
        // 2. VELOCIDADE DO USSD — PAINEL NEON
        // ============================================================

        val ussdPrefs = getSharedPreferences(
            "nguiraze_ussd_config",
            MODE_PRIVATE
        )

        val roxo = Color.rgb(157, 105, 255)
        val azulNeon = Color.rgb(45, 145, 255)
        val verdeNeon = Color.rgb(48, 220, 135)
        val laranja = Color.rgb(255, 175, 45)
        val vermelho = Color.rgb(245, 85, 85)

data class ModoVelocidade(
    val first: String,
    val second: String,
    val third: String,
    val fourth: String
)

val modosVelocidade = listOf(
    ModoVelocidade("seguro", "Seguro", "Máxima fiabilidade.", "900"),
    ModoVelocidade("automatico", "Automático", "O bot escolhe o melhor para cada marca.", "650"),
    ModoVelocidade("rapido", "Rápido", "Escreve e envia logo que o diálogo aparece.", "400"),
    ModoVelocidade("ultra", "Ultra", "Leitura mais frequente. Modo avançado.", "250")
)

        val conteudoVelocidade = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun atualizarPainelVelocidade() {

            val modoAtual = ussdPrefs.getString(
                "modo_velocidade_ussd",
                "automatico"
            ) ?: "automatico"

            val modo = modosVelocidade.firstOrNull {
                it.first == modoAtual
            } ?: modosVelocidade[1]

            conteudoVelocidade.removeAllViews()

            val corModo = when (modo.first) {
                "seguro" -> verdeNeon
                "automatico" -> roxo
                "rapido" -> laranja
                else -> vermelho
            }

            // CARTÃO DO MODO ACTIVO
            val cardAtivo = cardBox(
                cardNavy,
                corModo
            ).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(16), dp(16), dp(15))
            }

            cardAtivo.addView(
                txt("✦  MODO ACTIVO", 11f, corModo, true)
            )

            val linhaAtiva = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(7), 0, dp(5))
            }

            linhaAtiva.addView(
                txt(
                    modo.second,
                    23f,
                    white,
                    true
                ),
                LinearLayout.LayoutParams(0, -2, 1f)
            )

            linhaAtiva.addView(
                txt(
                    "${modo.fourth}ms",
                    15f,
                    corModo,
                    true
                )
            )

            cardAtivo.addView(linhaAtiva)

            cardAtivo.addView(
                txt(
                    modo.third,
                    12f,
                    lightBlue
                )
            )

            // INDICADORES DE VELOCIDADE
            val barras = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(15), 0, dp(8))
            }

            val nivel = modosVelocidade.indexOfFirst {
                it.first == modo.first
            } + 1

            repeat(4) { indice ->
                val barra = View(this).apply {
                    background = roundRect(
                        if (indice < nivel) corModo else borderBlue,
                        if (indice < nivel) corModo else borderBlue,
                        8
                    )
                }

                barras.addView(
                    barra,
                    LinearLayout.LayoutParams(0, dp(6), 1f).apply {
                        marginEnd = dp(5)
                    }
                )
            }

            cardAtivo.addView(barras)

            val legenda = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            legenda.addView(
                txt("Mais fiável", 10f, lightBlue),
                LinearLayout.LayoutParams(0, -2, 1f)
            )

            legenda.addView(
                txt("Mais rápido", 10f, lightBlue)
            )

            cardAtivo.addView(legenda)

            conteudoVelocidade.addView(
                cardAtivo,
                LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(18)
                }
            )

            // TÍTULO DAS OPÇÕES
            conteudoVelocidade.addView(
                txt(
                    "ESCOLHE O MODO",
                    11f,
                    lightBlue,
                    true
                ).apply {
                    setPadding(0, 0, 0, dp(8))
                }
            )

            // CARTÕES DOS MODOS
            modosVelocidade.forEach { opcao ->

                val selecionada = modo.first == opcao.first

                val corOpcao = when (opcao.first) {
                    "seguro" -> verdeNeon
                    "automatico" -> azulNeon
                    "rapido" -> laranja
                    else -> vermelho
                }

                val itemCard = cardBox(
                    if (selecionada) cardNavy else cardDark,
                    if (selecionada) corOpcao else borderBlue
                ).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(13), dp(12), dp(13))

                    setOnClickListener {
                        ussdPrefs.edit()
                            .putString("modo_velocidade_ussd", opcao.first)
                            .apply()

                        atualizarPainelVelocidade()
                    }
                }

                val icone = when (opcao.first) {
                    "seguro" -> "🛡"
                    "automatico" -> "✦"
                    "rapido" -> "⚡"
                    else -> "🔥"
                }

                itemCard.addView(
                    txt(
                        icone,
                        23f,
                        corOpcao,
                        true
                    )
                )

                val informacao = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, dp(5), 0)
                }

                val tituloOpcao = if (selecionada) {
                    "✓  ${opcao.second}"
                } else {
                    opcao.second
                }

                informacao.addView(
                    txt(
                        tituloOpcao,
                        14f,
                        if (selecionada) corOpcao else white,
                        true
                    )
                )

                informacao.addView(
                    txt(
                        opcao.third,
                        11f,
                        lightBlue
                    ).apply {
                        setPadding(0, dp(3), 0, 0)
                    }
                )

                if (opcao.first == "automatico") {
                    informacao.addView(
                        txt("★ Recomendado", 10f, roxo, true)
                    )
                }

                if (opcao.first == "ultra") {
                    informacao.addView(
                        txt("AVANÇADO", 10f, vermelho, true)
                    )
                }

                itemCard.addView(
                    informacao,
                    LinearLayout.LayoutParams(0, -2, 1f)
                )

                itemCard.addView(
                    txt(
                        "${modo.fourth} ms",
                        12f,
                        corOpcao,
                        true
                    )
                )

                conteudoVelocidade.addView(
                    itemCard,
                    LinearLayout.LayoutParams(-1, -2).apply {
                        bottomMargin = dp(9)
                    }
                )
            }

            // INFORMAÇÕES DO TELEMÓVEL
            val fabricante = Build.MANUFACTURER.replaceFirstChar {
                it.uppercase()
            }

            val cardAparelho = cardBox(
                cardNavy,
                borderBlue
            ).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(14), dp(14), dp(14))
            }

            cardAparelho.addView(
                txt("▣  ESTE TELEMÓVEL", 14f, white, true)
            )

            cardAparelho.addView(
                txt(
                    "Aparelho: $fabricante (${Build.MODEL})",
                    12f,
                    lightBlue
                ).apply {
                    setPadding(0, dp(9), 0, dp(5))
                }
            )

            cardAparelho.addView(
                txt(
                    "Modo aplicado: ${modo.second}",
                    12f,
                    corModo,
                    true
                )
            )

            conteudoVelocidade.addView(
                cardAparelho,
                LinearLayout.LayoutParams(-1, -2).apply {
                    topMargin = dp(9)
                }
            )

            // AVISO
            conteudoVelocidade.addView(
                txt(
                    "ⓘ  A mudança aplica-se à próxima operação USSD. " +
                    "A velocidade real também depende da resposta da rede. " +
                    "Se ocorrerem falhas, regressa ao Automático ou Seguro.",
                    11f,
                    lightBlue
                ).apply {
                    setPadding(dp(12), dp(13), dp(12), dp(8))
                }
            )
        }

        atualizarPainelVelocidade()

        adicionarSecao(
            "Velocidade do USSD",
            "● Painel de desempenho",
            conteudoVelocidade,
            roxo
        )
        
// ============================================================
// APARÊNCIA E TEMAS
// ============================================================

val temaPrefs = getSharedPreferences(
    "nguiraze_net_dados",
    MODE_PRIVATE
)

val temas = listOf(
    "PADRAO" to "Padrão",
    "VODACOM" to "Vodacom",
    "MPESA" to "M-Pesa",
    "CLASSICO" to "Clássico",
    "PRETO" to "Preto Total",
    "OCEANO" to "Oceano",
    "VERMELHO_BRANCO" to "Vermelho & Branco",
    "BRANCO" to "Branco Puro",
    "OURO" to "Ouro Real"
)

val conteudoTemas = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
}

temas.forEach { tema ->

    val opcao = RadioButton(this).apply {
        text = tema.second
        textSize = 14f
        setTextColor(white)
        buttonTintList = ColorStateList.valueOf(cyan)

        isChecked = tema.first == temaPrefs.getString(
            "tema_aplicativo",
            "PADRAO"
        )

        setOnClickListener {
            temaPrefs.edit()
                .putString("tema_aplicativo", tema.first)
                .apply()

            recreate()
        }
    }

    conteudoTemas.addView(opcao)
}

adicionarSecao(
    nome = "Aparência e Temas",
    estadoTexto = "● Personalizar visual",
    conteudo = conteudoTemas,
    corEstado = cyan,
    tipoIcone = "CHECK",
    corIcone = cyan,
    corFundoIcone = cardNavy
)   
// ============================================================
// AVISOS POR VOZ
// ============================================================

val vozPrefs = getSharedPreferences("nguiraze_voz_config", MODE_PRIVATE)

val conteudoVoz = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
}

fun adicionarTituloVoz(texto: String) {
    conteudoVoz.addView(
        txt(texto, 13f, yellow, true).apply {
            setPadding(0, dp(12), 0, dp(5))
        }
    )
}

fun adicionarCampoVoz(
    chave: String,
    textoPadrao: String,
    descricao: String
): EditText {
    conteudoVoz.addView(txt(descricao, 12f, lightBlue))

    val campo = EditText(this).apply {
        setText(vozPrefs.getString(chave, textoPadrao))
        setTextColor(white)
        setHintTextColor(lightBlue)
        textSize = 13f
        minLines = 2
        maxLines = 4
        gravity = Gravity.TOP
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = roundRect(cardNavy, borderBlue, 10)
    }

    campo.addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(
            s: CharSequence?, start: Int, count: Int, after: Int
        ) {}

        override fun onTextChanged(
            s: CharSequence?, start: Int, before: Int, count: Int
        ) {
            vozPrefs.edit().putString(chave, s.toString()).apply()
        }

        override fun afterTextChanged(s: android.text.Editable?) {}
    })

    conteudoVoz.addView(
        campo,
        LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(5)
        }
    )

    return campo
}

// ATIVAR OU DESATIVAR
adicionarTituloVoz("CONTROLO DE VOZ")

val switchVoz = Switch(this).apply {
    text = "Ativar avisos automáticos"
    textSize = 14f
    setTextColor(white)
    isChecked = vozPrefs.getBoolean("voz_ativa", true)

    setOnCheckedChangeListener { _, ativo ->
        vozPrefs.edit().putBoolean("voz_ativa", ativo).apply()
    }
}

conteudoVoz.addView(switchVoz)

// ANÚNCIO DE INÍCIO DO ENVIO
adicionarTituloVoz("INÍCIO DA TRANSFERÊNCIA")

val switchInicioVoz = Switch(this).apply {
    text = "Anunciar quando iniciar o envio"
    textSize = 14f
    setTextColor(white)

    isChecked = vozPrefs.getBoolean(
        "voz_inicio_ativa", true
    )

    setOnCheckedChangeListener { _, ativo ->
        vozPrefs.edit()
            .putBoolean("voz_inicio_ativa", ativo)
            .apply()
    }
}

conteudoVoz.addView(switchInicioVoz)

// MENSAGEM PERSONALIZADA DO INÍCIO
adicionarCampoVoz(
    "voz_inicio",
    "Solicitando {megas} megabytes para o cliente {numero}.",
    "Mensagem falada quando o executor iniciar o envio:"
)

// MENSAGENS PERSONALIZADAS
adicionarTituloVoz("TRANSFERÊNCIA CONCLUÍDA")

adicionarCampoVoz(
    "voz_concluido",
    "Transferência concluída com sucesso! Cliente {numero}, {megas} megabytes enviados.",
    "Mensagem falada quando a transferência for concluída:"
)

adicionarTituloVoz("TRANSFERÊNCIA INCERTA")

adicionarCampoVoz(
    "voz_incerto",
    "Falha, Transferência anormal {numero}. Verifique o resultado.",
    "Mensagem falada quando o resultado for incerto:"
)

adicionarTituloVoz("TRANSFERÊNCIA FALHOU")

adicionarCampoVoz(
    "voz_falhou",
    "Transferência falhou para o cliente {numero}. {megas} megabytes não confirmados.",
    "Mensagem falada quando a transferência falhar:"
)

adicionarTituloVoz("TEMPO ESGOTADO")

adicionarCampoVoz(
    "voz_timeout",
    "Atenção! Tempo de confirmação esgotado para o cliente {numero}.",
    "Mensagem falada quando o tempo terminar:"
)

// TIPO DE VOZ
adicionarTituloVoz("TIPO DE VOZ")

val grupoTipoVoz = RadioGroup(this).apply {
    orientation = RadioGroup.HORIZONTAL
}

val vozMasculina = RadioButton(this).apply {
    id = View.generateViewId()
    text = "Masculina"
    textSize = 13f
    setTextColor(white)
}

val vozFeminina = RadioButton(this).apply {
    id = View.generateViewId()
    text = "Feminina"
    textSize = 13f
    setTextColor(white)
}

grupoTipoVoz.addView(vozMasculina)
grupoTipoVoz.addView(vozFeminina)

val tipoGuardado =
    vozPrefs.getString("voz_tipo", "masculina") ?: "masculina"

grupoTipoVoz.check(
    if (tipoGuardado == "feminina") vozFeminina.id
    else vozMasculina.id
)

grupoTipoVoz.setOnCheckedChangeListener { _, id ->
    vozPrefs.edit()
        .putString(
            "voz_tipo",
            if (id == vozFeminina.id) "feminina" else "masculina"
        )
        .apply()
}

conteudoVoz.addView(grupoTipoVoz)

// VOLUME
adicionarTituloVoz("VOLUME DOS AVISOS")

val textoVolume = txt(
    "",
    13f,
    white,
    true
)

val volumeGuardado = vozPrefs.getInt("voz_volume", 80)
    .coerceIn(0, 100)

textoVolume.text = "Volume: $volumeGuardado%"

conteudoVoz.addView(textoVolume)

val controleVolume = SeekBar(this).apply {
    max = 100
    progress = volumeGuardado

    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(
            seekBar: SeekBar?,
            progress: Int,
            fromUser: Boolean
        ) {
            textoVolume.text = "Volume: $progress%"

            if (fromUser) {
                vozPrefs.edit()
                    .putInt("voz_volume", progress)
                    .apply()
            }
        }

        override fun onStartTrackingTouch(seekBar: SeekBar?) {}

        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
    })
}

conteudoVoz.addView(
    controleVolume,
    LinearLayout.LayoutParams(-1, -2)
)

conteudoVoz.addView(
    txt(
        "Este volume controla a intensidade dos anúncios, sem alterar diretamente o volume das chamadas.",
        11f,
        lightBlue
    )
)

// VELOCIDADE
adicionarTituloVoz("VELOCIDADE DA FALA")

val grupoVelocidade = RadioGroup(this).apply {
    orientation = RadioGroup.HORIZONTAL
}

val velocidades = listOf(
    "0.8" to "Lenta",
    "1.0" to "Normal",
    "1.2" to "Rápida"
)

velocidades.forEach { (valor, nome) ->
    val opcao = RadioButton(this).apply {
        text = nome
        textSize = 12f
        setTextColor(white)
        tag = valor
    }
    grupoVelocidade.addView(opcao)
}

val velocidadeGuardada =
    vozPrefs.getString("voz_velocidade", "1.0") ?: "1.0"

for (i in 0 until grupoVelocidade.childCount) {
    val opcao = grupoVelocidade.getChildAt(i) as RadioButton
    if (opcao.tag.toString() == velocidadeGuardada) {
        opcao.isChecked = true
    }
}

grupoVelocidade.setOnCheckedChangeListener { grupo, id ->
    val selecionado = grupo.findViewById<RadioButton>(id)
    vozPrefs.edit()
        .putString("voz_velocidade", selecionado.tag.toString())
        .apply()
}

conteudoVoz.addView(grupoVelocidade)

// REPETIÇÃO
adicionarTituloVoz("REPETIÇÃO DOS AVISOS")

val grupoRepeticao = RadioGroup(this).apply {
    orientation = RadioGroup.HORIZONTAL
}

val umaVez = RadioButton(this).apply {
    id = View.generateViewId()
    text = "Uma vez"
    textSize = 12f
    setTextColor(white)
}

val duasVezes = RadioButton(this).apply {
    id = View.generateViewId()
    text = "Duas vezes"
    textSize = 12f
    setTextColor(white)
}

grupoRepeticao.addView(umaVez)
grupoRepeticao.addView(duasVezes)

val repeticaoGuardada = vozPrefs.getInt("voz_repeticao", 1)

grupoRepeticao.check(
    if (repeticaoGuardada == 2) duasVezes.id else umaVez.id
)

grupoRepeticao.setOnCheckedChangeListener { _, id ->
    vozPrefs.edit()
        .putInt("voz_repeticao", if (id == duasVezes.id) 2 else 1)
        .apply()
}

conteudoVoz.addView(grupoRepeticao)

// TESTAR VOZ
adicionarTituloVoz("TESTE DE ÁUDIO")

val btnTestarVoz = TextView(this).apply {
    text = "🔊  TESTAR VOZ"
    textSize = 15f
    setTextColor(Color.BLACK)
    setTypeface(null, Typeface.BOLD)
    gravity = Gravity.CENTER
    setPadding(0, dp(16), 0, dp(16))
    background = roundRect(green, green, 14)

    setOnClickListener {
        testarVoz()
    }
}

conteudoVoz.addView(
    btnTestarVoz,
    LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = dp(12)
    }
)

adicionarSecao(
    nome = "Avisos por voz",
    estadoTexto = "● Configurável",
    conteudo = conteudoVoz,
    corEstado = green,
    tipoIcone = "VOICE",
    corIcone = green,
    corFundoIcone = Color.parseColor("#122B22")
)

        var numeroSync = prefsSmsSync.getString("numero_outro_telemovel", "") ?: ""
        var enviarAuto = prefsSmsSync.getBoolean("enviar_dados_auto", false)
        var receberAuto = prefsSmsSync.getBoolean("receber_dados_auto", true)
        var erroSync = prefsSmsSync.getBoolean("erro_sync", false)

        val totalEnviados = prefsSmsSync.getInt("sms_total_enviados", 0)
        val totalRecebidos = prefsSmsSync.getInt("sms_total_recebidos", 0)
        val ultimaSync = prefsSmsSync.getLong("ultima_sync", 0L)

        fun obterEstadoSyncTexto(): String {
            return when {
                erroSync -> "● Estado da sincronização: Erro"
                normalizarNumeroMocambique(numeroSync).length < 9 -> "● Estado da sincronização: Aguardando configuração"
                enviarAuto || receberAuto -> "● Estado da sincronização: Ativa"
                else -> "● Estado da sincronização: Aguardando configuração"
            }
        }

        fun obterCorEstadoSync(): Int {
            return when {
                erroSync -> red
                normalizarNumeroMocambique(numeroSync).length < 9 -> yellow
                enviarAuto || receberAuto -> green
                else -> yellow
            }
        }

        fun formatarUltimaSync(): String {
            return if (ultimaSync > 0L) {
                SimpleDateFormat("dd/MM/yyyy • HH:mm", Locale.getDefault()).format(Date(ultimaSync))
            } else {
                "Ainda não realizada"
            }
        }

        val conteudoSms = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val modoLabel = txt(
            "Estado: ${if (enviarAuto || receberAuto) "Automática" else "Desativada"}",
            13f,
            if (enviarAuto || receberAuto) cyan else lightBlue,
            true
        ).apply { setPadding(0, 0, 0, dp(10)) }
        conteudoSms.addView(modoLabel)

        conteudoSms.addView(
            txt("Número do outro telemóvel", 13f, lightBlue, true).apply {
                setPadding(0, 0, 0, dp(6))
            }
        )

        val linhaNumero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val campoNumero = EditText(this).apply {
            setText(numeroSync)
            hint = "+258 84 xxxxxxx"
            inputType = InputType.TYPE_CLASS_PHONE
            setTextColor(white)
            setHintTextColor(lightBlue)
            textSize = 14f
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundRect(cardDark, borderBlue, 8)
        }
        linhaNumero.addView(campoNumero, LinearLayout.LayoutParams(0, -2, 1f))

        val estadoSyncLabel = txt(
            obterEstadoSyncTexto(),
            12f,
            obterCorEstadoSync(),
            true
        ).apply { setPadding(0, dp(12), 0, dp(8)) }

        fun atualizarEstadoVisualSync() {
            val ativa = enviarAuto || receberAuto
            modoLabel.text = "Estado: ${if (ativa) "Automática" else "Desativada"}"
            modoLabel.setTextColor(if (ativa) cyan else lightBlue)
            estadoSyncLabel.text = obterEstadoSyncTexto()
            estadoSyncLabel.setTextColor(obterCorEstadoSync())
        }

        val btnGuardarNumero = Button(this).apply {
            text = "Guardar"
            textSize = 13f
            setTextColor(cardDark)
            setBackgroundColor(cyan)
            setPadding(dp(14), dp(8), dp(14), dp(8))

            setOnClickListener {
                val digitado = campoNumero.text.toString().trim()
                val digitos = normalizarNumeroMocambique(digitado)

                if (digitos.length < 9) {
                    erroSync = true
                    prefsSmsSync.edit().putBoolean("erro_sync", true).apply()
                    atualizarEstadoVisualSync()
                    Toast.makeText(
                        this@MainActivity,
                        "Número inválido. Verifica o número.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                numeroSync = digitos
                erroSync = false

                prefsSmsSync.edit()
                    .putString("numero_outro_telemovel", numeroSync)
                    .putBoolean("erro_sync", false)
                    .apply()

                atualizarEstadoVisualSync()
                Toast.makeText(this@MainActivity, "Número guardado com sucesso.", Toast.LENGTH_SHORT).show()
            }
        }
        linhaNumero.addView(
            btnGuardarNumero,
            LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) }
        )
        conteudoSms.addView(linhaNumero)

        val switchEnviar = Switch(this).apply {
            text = "Enviar dados automaticamente"
            isChecked = enviarAuto
            setTextColor(white)
            textSize = 14f
            setPadding(0, dp(12), 0, dp(8))
            setOnCheckedChangeListener { _, marcado ->
                enviarAuto = marcado
                prefsSmsSync.edit().putBoolean("enviar_dados_auto", marcado).apply()
                atualizarEstadoVisualSync()
            }
        }
        conteudoSms.addView(switchEnviar)

        val switchReceber = Switch(this).apply {
            text = "Receber dados automaticamente"
            isChecked = receberAuto
            setTextColor(white)
            textSize = 14f
            setPadding(0, dp(4), 0, dp(12))
            setOnCheckedChangeListener { _, marcado ->
                receberAuto = marcado
                prefsSmsSync.edit().putBoolean("receber_dados_auto", marcado).apply()
                atualizarEstadoVisualSync()
            }
        }
        conteudoSms.addView(switchReceber)

        val caixaDados = cardBox(cardDark, borderBlue).apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        caixaDados.addView(
            txt("DADOS ENVIADOS / SINCRONIZAÇÃO", 13f, cyan, true).apply {
                setPadding(0, 0, 0, dp(10))
            }
        )
        caixaDados.addView(txt("SMS enviados: $totalEnviados", 13f, lightBlue))
        caixaDados.addView(
            txt("SMS recebidos: $totalRecebidos", 13f, lightBlue).apply {
                setPadding(0, dp(6), 0, dp(6))
            }
        )
        caixaDados.addView(txt("Última sincronização:", 12f, lightBlue, true))
        caixaDados.addView(txt(formatarUltimaSync(), 13f, white))

        conteudoSms.addView(caixaDados)
        conteudoSms.addView(estadoSyncLabel)

        val btnSincronizar = TextView(this).apply {
            text = "⟳  SINCRONIZAR AGORA"
            textSize = 15f
            setTextColor(Color.BLACK)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(16))
            background = roundRect(green, green, 14)

            setOnClickListener {
                val destinoLimpo = normalizarNumeroMocambique(campoNumero.text.toString().trim())
                when {
                    destinoLimpo.length < 9 -> {
                        erroSync = true
                        prefsSmsSync.edit().putBoolean("erro_sync", true).apply()
                        atualizarEstadoVisualSync()
                        Toast.makeText(
                            this@MainActivity,
                            "Guarda primeiro um número válido do outro telemóvel.",
                            Toast.LENGTH_LONG
                        ).show()
                    }

                    !enviarAuto && !receberAuto -> {
                        Toast.makeText(
                            this@MainActivity,
                            "Ativa o envio ou a receção automática.",
                            Toast.LENGTH_LONG
                        ).show()
                    }

                    else -> {
                        numeroSync = destinoLimpo
                        prefsSmsSync.edit().putString("numero_outro_telemovel", numeroSync).apply()

                        val idSync = System.currentTimeMillis().toString()
                        val enviado = enviarSmsSync(
                            "NGSYNC|SEND|$idSync|841234567|100|$simSelecionado",
                            numeroSync
                        )
                        erroSync = !enviado
                        atualizarEstadoVisualSync()

                        if (enviado) {
                            Toast.makeText(
                                this@MainActivity,
                                "Ping de sincronização enviado para $numeroSync.",
                                Toast.LENGTH_SHORT
                            ).show()
                            navegarPara("Config")
                        }
                    }
                }
            }
        }

        val margemBotao = LinearLayout.LayoutParams(-1, -2)
        margemBotao.topMargin = dp(12)
        conteudoSms.addView(btnSincronizar, margemBotao)

        adicionarSecao(
            "SINCRONIZAÇÃO POR SMS",
            if (enviarAuto || receberAuto) "● Automática" else "● Desativada",
            conteudoSms,
            if (enviarAuto || receberAuto) cyan else lightBlue
        )


        
        // ============================================================
        // PAINEL DE CONEXÕES & MULTI-TELEFONE (CENTRAL / EXECUTORES)
        // ============================================================

        val cBgCardImg = Color.parseColor("#151B26")
        val cBorderImg = Color.parseColor("#232C3D")
        val cSubImg = Color.parseColor("#8A94A6")
        val cRedBtnImg = Color.parseColor("#E11D2E")
        val cBadgeGreenBg = Color.parseColor("#132A24")
        val cBadgeBlueBg = Color.parseColor("#132238")

        val netPrefs = getSharedPreferences("nguiraze_net_dados", MODE_PRIVATE)
        var netAtiva = netPrefs.getBoolean("internet_sync_ativo", true)
        var isExecutorAtual = AgentClusterManager.isExecutor(this)
        val meuDeviceId = AgentClusterManager.obterDeviceId(this)
        val urlFirebaseAtual = InternetSyncManager.obterBaseUrl(this)
        val totalNetEnviados = prefsSmsSync.getInt("net_total_enviados", 0)

        fun obterResumoCabecalhoCluster(): String {
            if (!netAtiva) return "Desligado"
            return if (isExecutorAtual) {
                "Ativo • Executor (${AgentClusterManager.obterMeuAgenteId(this)})"
            } else {
                val agentes = AgentClusterManager.listarAgentes(this)
                val onlineCount = agentes.count { it.isOnline() }
                "Central • $onlineCount/${agentes.size} agente(s) online"
            }
        }

        val cardConexoes = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(cBgCardImg, cBorderImg, 16)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        var conexoesExpandido = netPrefs.getBoolean("painel_conexoes_aberto", false)


        val headerConexoes = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val badgeIconeNet = TextView(this).apply {
            text = "📡"
            textSize = 18f
            gravity = Gravity.CENTER
            background = roundRect(
                if (netAtiva) cBadgeGreenBg else cBadgeBlueBg,
                if (netAtiva) cBadgeGreenBg else cBadgeBlueBg,
                12
            )
        }
        headerConexoes.addView(badgeIconeNet, LinearLayout.LayoutParams(dp(42), dp(42)))

        val colTituloNet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(8), 0)
        }

        val tituloNet = txt("Painel de conexões (Multi-Telefone)", 15.5f, white, true)
        val subtituloNet = txt(obterResumoCabecalhoCluster(), 12.5f, cSubImg)
        colTituloNet.addView(tituloNet)
        colTituloNet.addView(subtituloNet)
        headerConexoes.addView(colTituloNet, LinearLayout.LayoutParams(0, -2, 1f))

        val setaNet = txt(if (conexoesExpandido) "^" else "v", 16f, cSubImg, true)
        headerConexoes.addView(setaNet)
        cardConexoes.addView(headerConexoes)

        // Conteúdo interno expansível
        val corpoNet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(4))
            visibility = if (conexoesExpandido) View.VISIBLE else View.GONE
        }


        // Identidade única deste aparelho
        val boxIdentidade = cardBox(Color.parseColor("#0B0E14"), cBorderImg).apply {
            setPadding(dp(12), dp(10), dp(12), dp(10))
            addView(txt("IDENTIFICAÇÃO DESTE TELEFONE", 11f, cyan, true))
            addView(
                txt("Device ID: $meuDeviceId", 12.5f, white, true).apply {
                    setPadding(0, dp(4), 0, 0)
                }
            )
        }
        corpoNet.addView(
            boxIdentidade,
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        )

        val switchInternet = Switch(this).apply {
            text = "Ativar canal Internet (Firebase Realtime)"
            isChecked = netAtiva
            setTextColor(white)
            textSize = 13.5f
            setPadding(0, 0, 0, dp(12))
            setOnCheckedChangeListener { _, marcado ->
                netAtiva = marcado
                netPrefs.edit().putBoolean("internet_sync_ativo", marcado).apply()
                subtituloNet.text = obterResumoCabecalhoCluster()
                badgeIconeNet.background = roundRect(
                    if (marcado) cBadgeGreenBg else cBadgeBlueBg,
                    if (marcado) cBadgeGreenBg else cBadgeBlueBg,
                    12
                )
            }
        }
        corpoNet.addView(switchInternet)

        // Escolha do papel: CENTRAL vs EXECUTOR
        corpoNet.addView(
            txt("Função deste telemóvel na rede", 12f, cSubImg, true).apply {
                setPadding(0, 0, 0, dp(6))
            }
        )

        val grupoPapel = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
        }

        val radioCentral = RadioButton(this).apply {
            id = View.generateViewId()
            text = "Cell Mãe (Central)"
            textSize = 13f
            setTextColor(white)
        }

        val radioExecutor = RadioButton(this).apply {
            id = View.generateViewId()
            text = "Executor (Agente)"
            textSize = 13f
            setTextColor(white)
        }

        grupoPapel.addView(radioCentral)
        grupoPapel.addView(radioExecutor)
        grupoPapel.check(if (isExecutorAtual) radioExecutor.id else radioCentral.id)
        corpoNet.addView(grupoPapel)

        // Container específico quando o aparelho é EXECUTOR
        val boxConfigExecutor = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (isExecutorAtual) View.VISIBLE else View.GONE
            setPadding(0, dp(10), 0, dp(6))
        }

        boxConfigExecutor.addView(
            txt("Identificação deste Agente Executor (ex: AGENTE_1, AGENTE_2, AGENTE_3)", 12f, yellow, true).apply {
                setPadding(0, 0, 0, dp(6))
            }
        )

        val linhaAgenteExecutor = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val campoMeuAgente = EditText(this).apply {
            setText(AgentClusterManager.obterMeuAgenteId(this@MainActivity))
            hint = "AGENTE_1"
            setTextColor(white)
            setHintTextColor(cSubImg)
            textSize = 13.5f
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundRect(Color.parseColor("#0B0E14"), cBorderImg, 10)
        }
        linhaAgenteExecutor.addView(campoMeuAgente, LinearLayout.LayoutParams(0, -2, 1f))

        val btnSalvarMeuAgente = Button(this).apply {
            text = "Definir"
            textSize = 12.5f
            setTextColor(cardDark)
            setBackgroundColor(green)
            setOnClickListener {
                val idNorm = AgentClusterManager.normalizarAgenteId(campoMeuAgente.text.toString())
                AgentClusterManager.definirMeuAgenteId(this@MainActivity, idNorm)
                campoMeuAgente.setText(idNorm)
                subtituloNet.text = obterResumoCabecalhoCluster()
                Toast.makeText(
                    this@MainActivity,
                    "Este telemóvel agora opera como $idNorm.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        linhaAgenteExecutor.addView(
            btnSalvarMeuAgente,
            LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) }
        )
        boxConfigExecutor.addView(linhaAgenteExecutor)
        corpoNet.addView(boxConfigExecutor)

        // Container específico quando o aparelho é CENTRAL (CELL MÃE)
        val boxPainelCentral = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (!isExecutorAtual) View.VISIBLE else View.GONE
            setPadding(0, dp(12), 0, dp(6))
        }

        val agentesCadastrados = AgentClusterManager.listarAgentes(this)
        val indiceVez = AgentClusterManager.obterIndiceSequenciaAtual(this)

        val retidosBruto = netPrefs.getString("central_pedidos_pendentes", "") ?: ""
        val qtdRetidos = try {
            if (retidosBruto.isBlank()) 0 else org.json.JSONArray(retidosBruto).length()
        } catch (_: Exception) {
            0
        }

        val resumoFilaCentral = cardBox(Color.parseColor("#0B0E14"), cBorderImg).apply {
            setPadding(dp(12), dp(10), dp(12), dp(10))
            val agenteDaVezNome = agentesCadastrados.getOrNull(indiceVez)?.agenteId ?: "Fim da sequência"
            addView(txt("SEQUÊNCIA AUTOMÁTICA: $agenteDaVezNome", 12f, yellow, true))
            addView(
                txt(
                    "Pedidos aguardando agente online: $qtdRetidos  •  Enviados Net: $totalNetEnviados",
                    12f,
                    if (qtdRetidos > 0) yellow else lightBlue
                ).apply { setPadding(0, dp(4), 0, 0) }
            )
        }
        boxPainelCentral.addView(
            resumoFilaCentral,
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        )

        // Lista de Agentes na Central
        agentesCadastrados.forEachIndexed { idx, ag ->
            val online = ag.isOnline()
            val naVez = idx == indiceVez

            val itemAgente = cardBox(Color.parseColor("#0B0E14"), if (naVez) yellow else cBorderImg).apply {
                setPadding(dp(12), dp(10), dp(12), dp(10))

                val linhaTop = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                linhaTop.addView(
                    txt(
                        "${ag.agenteId} — ${ag.nome}${if (naVez) "  ★ NA VEZ" else ""}",
                        13f,
                        white,
                        true
                    ),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                linhaTop.addView(
                    txt(
                        if (online) "● ONLINE" else "● OFFLINE",
                        11.5f,
                        if (online) green else red,
                        true
                    )
                )
                addView(linhaTop)

                val infoLimite = "Concluídos: ${ag.concluidosHoje}/${ag.limiteDiario} (Em curso: ${ag.emExecucao}) • SIM1: ${ag.sim1Usados} | SIM2: ${ag.sim2Usados}"
                addView(txt(infoLimite, 11.5f, lightBlue).apply { setPadding(0, dp(4), 0, 0) })

                val infoTel = "SMS Reserva: ${ag.numeroSms.ifBlank { "Não definido" }} • Device: ${ag.deviceIdVinculado.ifBlank { "Aguardando" }}"
                addView(txt(infoTel, 11f, cSubImg).apply { setPadding(0, dp(2), 0, dp(8)) })

                val linhaAcoes = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                }

                val btnEscolherVez = TextView(this@MainActivity).apply {
                    text = if (naVez) "✓ Na vez" else "Colocar na vez"
                    textSize = 11.5f
                    setTextColor(if (naVez) Color.BLACK else white)
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    background = roundRect(
                        if (naVez) yellow else cardNavy,
                        if (naVez) yellow else borderBlue,
                        8
                    )
                    setOnClickListener {
                        AgentClusterManager.definirIndiceSequenciaManual(this@MainActivity, idx)
                        Toast.makeText(
                            this@MainActivity,
                            "Sequência posicionada manualmente em ${ag.agenteId}.",
                            Toast.LENGTH_SHORT
                        ).show()
                        navegarPara("Config")
                    }
                }
                linhaAcoes.addView(btnEscolherVez)

                if (agentesCadastrados.size > 1) {
                    val btnRemoverAg = TextView(this@MainActivity).apply {
                        text = "Remover"
                        textSize = 11.5f
                        setTextColor(red)
                        gravity = Gravity.CENTER
                        setPadding(dp(10), dp(6), dp(10), dp(6))
                        background = roundRect(cardNavy, red, 8)
                        setOnClickListener {
                            AgentClusterManager.removerAgente(this@MainActivity, ag.agenteId)
                            navegarPara("Config")
                        }
                    }
                    linhaAcoes.addView(
                        btnRemoverAg,
                        LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) }
                    )
                }

                addView(linhaAcoes)
            }

            boxPainelCentral.addView(
                itemAgente,
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            )
        }

        // Formulário para cadastrar ou atualizar agente
        val boxNovoAgente = cardBox(cardNavy, borderBlue).apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
            addView(txt("CADASTRAR / ATUALIZAR AGENTE", 12f, cyan, true))

            val proximoNum = agentesCadastrados.size + 1
            val campoIdNovo = EditText(this@MainActivity).apply {
                setText("AGENTE_$proximoNum")
                hint = "ID (ex: AGENTE_2)"
                setTextColor(white)
                setHintTextColor(cSubImg)
                textSize = 13f
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = roundRect(Color.parseColor("#0B0E14"), cBorderImg, 8)
            }
            addView(campoIdNovo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

            val campoNomeNovo = EditText(this@MainActivity).apply {
                setText("Agente $proximoNum")
                hint = "Nome (ex: Agente 2 - Telefone C)"
                setTextColor(white)
                setHintTextColor(cSubImg)
                textSize = 13f
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = roundRect(Color.parseColor("#0B0E14"), cBorderImg, 8)
            }
            addView(campoNomeNovo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

            val linhaSmsLimite = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            val campoSmsNovo = EditText(this@MainActivity).apply {
                hint = "Número SMS (84xxxxxxx)"
                inputType = InputType.TYPE_CLASS_PHONE
                setTextColor(white)
                setHintTextColor(cSubImg)
                textSize = 13f
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = roundRect(Color.parseColor("#0B0E14"), cBorderImg, 8)
            }
            linhaSmsLimite.addView(campoSmsNovo, LinearLayout.LayoutParams(0, -2, 1.4f))

            val campoLimiteNovo = EditText(this@MainActivity).apply {
                setText("20")
                hint = "Limite"
                inputType = InputType.TYPE_CLASS_NUMBER
                setTextColor(white)
                setHintTextColor(cSubImg)
                textSize = 13f
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = roundRect(Color.parseColor("#0B0E14"), cBorderImg, 8)
            }
            linhaSmsLimite.addView(
                campoLimiteNovo,
                LinearLayout.LayoutParams(0, -2, 0.7f).apply { leftMargin = dp(6) }
            )
            addView(linhaSmsLimite, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

            val btnSalvarAgente = TextView(this@MainActivity).apply {
                text = "+ GUARDAR AGENTE"
                textSize = 13f
                setTextColor(Color.BLACK)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(12))
                background = roundRect(green, green, 10)
                setOnClickListener {
                    val idAg = campoIdNovo.text.toString()
                    val nomeAg = campoNomeNovo.text.toString().trim()
                    val smsAg = campoSmsNovo.text.toString().trim()
                    val limAg = campoLimiteNovo.text.toString().toIntOrNull() ?: 20

                    AgentClusterManager.salvarOuAtualizarAgente(
                        context = this@MainActivity,
                        agenteId = idAg,
                        nome = nomeAg,
                        numeroSms = smsAg,
                        limiteDiario = limAg,
                        ativo = true
                    )
                    Toast.makeText(
                        this@MainActivity,
                        "Agente ${AgentClusterManager.normalizarAgenteId(idAg)} guardado!",
                        Toast.LENGTH_SHORT
                    ).show()
                    navegarPara("Config")
                }
            }
            addView(btnSalvarAgente, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        boxPainelCentral.addView(boxNovoAgente)
        corpoNet.addView(boxPainelCentral)

        grupoPapel.setOnCheckedChangeListener { _, checkedId ->
            isExecutorAtual = checkedId == radioExecutor.id
            AgentClusterManager.definirPapelDispositivo(
                this@MainActivity,
                if (isExecutorAtual) AgentClusterManager.PAPEL_EXECUTOR else AgentClusterManager.PAPEL_CENTRAL
            )
            boxConfigExecutor.visibility = if (isExecutorAtual) View.VISIBLE else View.GONE
            boxPainelCentral.visibility = if (!isExecutorAtual) View.VISIBLE else View.GONE
            subtituloNet.text = obterResumoCabecalhoCluster()
        }

        // URL do Firebase Realtime Database
        corpoNet.addView(
            txt("URL do Firebase Realtime Database", 12f, cSubImg, true).apply {
                setPadding(0, dp(12), 0, dp(6))
            }
        )

        val campoUrlFirebase = EditText(this).apply {
            setText(urlFirebaseAtual)
            hint = InternetSyncManager.URL_PADRAO_FIREBASE
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(white)
            setHintTextColor(cSubImg)
            textSize = 13f
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = roundRect(Color.parseColor("#0B0E14"), cBorderImg, 12)
        }
        corpoNet.addView(campoUrlFirebase, LinearLayout.LayoutParams(-1, -2))

        val btnGuardarNet = TextView(this).apply {
            text = "GUARDAR & SINCRONIZAR AGORA"
            textSize = 13.5f
            setTextColor(white)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(15), 0, dp(15))
            background = roundRect(cRedBtnImg, cRedBtnImg, 14)
            setOnClickListener {
                InternetSyncManager.guardarBaseUrl(
                    this@MainActivity,
                    campoUrlFirebase.text.toString()
                )
                if (AgentClusterManager.isCentral(this@MainActivity)) {
                    InternetSyncManager.sincronizarCentralInternet(this@MainActivity) {
                        runOnUiThread {
                            SmsOperadoraReceiver.processarPedidosRetidosCentral(this@MainActivity)
                            navegarPara("Config")
                        }
                    }
                }
                Toast.makeText(
                    this@MainActivity,
                    "Configuração guardada e sincronizada!",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        corpoNet.addView(
            btnGuardarNet,
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
        )

        val btnTestarNet = TextView(this).apply {
            text = "TESTAR LIGAÇÃO FIREBASE"
            textSize = 13.5f
            setTextColor(white)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(15), 0, dp(15))
            background = roundRect(cRedBtnImg, cRedBtnImg, 14)
            setOnClickListener {
                val urlDigitada = campoUrlFirebase.text.toString()
                InternetSyncManager.guardarBaseUrl(this@MainActivity, urlDigitada)
                InternetSyncManager.testarConexao(this@MainActivity, urlDigitada) { _, msg ->
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        corpoNet.addView(
            btnTestarNet,
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        )

        cardConexoes.addView(corpoNet)

        headerConexoes.setOnClickListener {
            conexoesExpandido = !conexoesExpandido
            corpoNet.visibility = if (conexoesExpandido) View.VISIBLE else View.GONE
            setaNet.text = if (conexoesExpandido) "^" else "v"
        }

        content.addView(
            cardConexoes,
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        )



        // ============================================================
        // SMS ENVIADOS A CLIENTES E-MOLA
        // ============================================================
        val dadosPrefs = getSharedPreferences("nguiraze_net_dados", MODE_PRIVATE)
        val ultimoStatusSms = dadosPrefs.getString(
            "ultimo_sms_cliente_status",
            "Nenhum SMS automático enviado ainda."
        ) ?: "Nenhum SMS automático enviado ainda."

        val historicoSmsBruto = dadosPrefs.getString("historico_sms_clientes", "") ?: ""
        val linhasSms = historicoSmsBruto.lines().filter { it.isNotBlank() }.take(15)

        val conteudoSmsClientes = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val cardUltimoSms = cardBox(cardNavy, borderBlue).apply {
            addView(txt("ÚLTIMO ENVIO AUTOMÁTICO", 11f, lightBlue, true))
            addView(
                txt(
                    ultimoStatusSms,
                    13f,
                    if (ultimoStatusSms.startsWith("ENVIADO")) green else yellow,
                    true
                ).apply { setPadding(0, dp(4), 0, 0) }
            )
        }
        conteudoSmsClientes.addView(cardUltimoSms)

        if (linhasSms.isEmpty()) {
            conteudoSmsClientes.addView(
                txt(
                    "Ainda não há SMS registados para clientes E-Mola sem número.",
                    12f,
                    lightBlue
                ).apply { setPadding(0, dp(10), 0, 0) }
            )
        } else {
            conteudoSmsClientes.addView(
                txt("ÚLTIMOS SMS ENVIADOS", 11f, lightBlue, true).apply {
                    setPadding(0, dp(12), 0, dp(4))
                }
            )

            linhasSms.forEach { linha ->
                val partes = linha.split("|")
                val dataHora = partes.getOrNull(0) ?: "--"
                val numero = partes.getOrNull(1) ?: "--"
                val estadoEnvio = partes.getOrNull(2) ?: "--"
                val enviadoOk = estadoEnvio.startsWith("Enviado", ignoreCase = true) ||
    estadoEnvio.startsWith("Cliente respondeu", ignoreCase = true)


                val itemSms = cardBox(cardNavy, borderBlue).apply {
                    addView(txt("Cliente: $numero", 14f, white, true))
                    addView(
                        txt(
                            "$dataHora  •  $estadoEnvio",
                            12f,
                            if (enviadoOk) green else yellow
                        ).apply { setPadding(0, dp(2), 0, 0) }
                    )
                }

                conteudoSmsClientes.addView(
                    itemSms,
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
                )
            }

            val btnLimparSms = TextView(this).apply {
                text = "Limpar registo de SMS"
                textSize = 13f
                setTextColor(white)
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(12))
                background = roundRect(cardNavy, borderBlue, 10)

                setOnClickListener {
                    dadosPrefs.edit()
                        .remove("historico_sms_clientes")
                        .remove("ultimo_sms_cliente_status")
                        .apply()
                    content.removeAllViews()
                    telaConfig()
                }
            }

            conteudoSmsClientes.addView(
                btnLimparSms,
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
            )
        }

        adicionarSecao(
            "SMS a clientes E-Mola",
            "● ${linhasSms.size} registo(s)",
            conteudoSmsClientes,
            cyan
        )
    }


// ============================================================
// TESTAR AVISOS POR VOZ
// ============================================================

private fun testarVoz() {
    val prefs = getSharedPreferences(
        "nguiraze_voz_config",
        MODE_PRIVATE
    )

    lateinit var motorVoz: TextToSpeech

    motorVoz = TextToSpeech(this) { status ->
        if (status == TextToSpeech.SUCCESS) {

            var idioma = motorVoz.setLanguage(Locale("pt", "PT"))

            if (
                idioma == TextToSpeech.LANG_MISSING_DATA ||
                idioma == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                idioma = motorVoz.setLanguage(Locale("pt", "BR"))
            }

            if (
                idioma == TextToSpeech.LANG_MISSING_DATA ||
                idioma == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                Toast.makeText(
                    this,
                    "Voz portuguesa não disponível neste aparelho.",
                    Toast.LENGTH_LONG
                ).show()

                motorVoz.shutdown()
                return@TextToSpeech
            }

            val velocidade = prefs.getString(
                "voz_velocidade",
                "1.0"
            )?.toFloatOrNull() ?: 1.0f

            val tipoVoz = prefs.getString(
                "voz_tipo",
                "masculina"
            ) ?: "masculina"

            val volume = prefs.getInt(
                "voz_volume",
                80
            ).coerceIn(0, 100)

            motorVoz.setSpeechRate(velocidade)

            // Ajuste aproximado do timbre.
            motorVoz.setPitch(
                if (tipoVoz == "feminina") 1.15f else 0.90f
            )

            motorVoz.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}

                    override fun onDone(utteranceId: String?) {
                        runOnUiThread {
                            motorVoz.shutdown()
                        }
                    }

                    override fun onError(utteranceId: String?) {
                        runOnUiThread {
                            motorVoz.shutdown()
                            Toast.makeText(
                                this@MainActivity,
                                "Erro ao reproduzir o teste de voz.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            )

            val mensagem =
                "NGUIRAZE NET. Teste de voz realizado com sucesso. " +
                "Esta é a configuração de voz selecionada."

            val parametros = Bundle().apply {
                putFloat(
                    TextToSpeech.Engine.KEY_PARAM_VOLUME,
                    volume / 100f
                )
            }

            motorVoz.speak(
                mensagem,
                TextToSpeech.QUEUE_FLUSH,
                parametros,
                "teste_voz_config"
            )

        } else {
            Toast.makeText(
                this,
                "Não foi possível iniciar a voz do Android.",
                Toast.LENGTH_LONG
            ).show()

            motorVoz.shutdown()
        }
    }
}

    // ============================================================
    // TABELA DE PREÇOS
    // ============================================================

    fun telaTabela() {
        val prefs = preferencias
        val pacotes = mutableListOf<Pair<Int, Int>>()
        val dadosGuardados = prefs.getString("tabela_pacotes", "") ?: ""

        if (dadosGuardados.isNotBlank()) {
            dadosGuardados.split(";").forEach { item ->
                val partes = item.split(":")
                if (partes.size >= 2) {
                    val preco = partes[0].toIntOrNull()
                    val mb = partes[1].toIntOrNull()
                    if (preco != null && mb != null) {
                        pacotes.add(preco to mb)
                    }
                }
            }
        }

        fun guardarPacotes() {
            val dados = pacotes.joinToString(";") { "${it.first}:${it.second}" }
            prefs.edit().putString("tabela_pacotes", dados).apply()
        }

        fun campo(hintTexto: String, valor: String = ""): EditText {
            return EditText(this).apply {
                hint = hintTexto
                setText(valor)
                setTextColor(white)
                setHintTextColor(lightBlue)
                textSize = 15f
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundRect(bgTop, borderBlue, 12)
                inputType = InputType.TYPE_CLASS_NUMBER
            }
        }

        content.addView(txt("Tabela de preços", 20f, white, true))
        content.addView(txt("Pacotes e custos de venda", 12f, lightBlue))

        val cartao = cardBox(cardDark, borderBlue)

        val titulo = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        titulo.addView(txt("☷", 23f, green, true))

        val tituloTexto = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        tituloTexto.addView(txt("Tabela de preços", 17f, white, true))

        val estado = txt(
            if (pacotes.isEmpty()) "● Sem pacotes" else "● ${pacotes.size} pacotes",
            13f,
            yellow
        )
        tituloTexto.addView(estado)
        titulo.addView(tituloTexto, LinearLayout.LayoutParams(0, -2, 1f))

        val seta = txt(if (tabelaExpandida) "⌃" else "⌄", 22f, lightBlue, true)
        titulo.addView(seta)
        cartao.addView(titulo)

        val area = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(15), 0, 0)
            visibility = if (tabelaExpandida) View.VISIBLE else View.GONE
        }
        cartao.addView(area)

        var abrirEditor: ((Int?) -> Unit)? = null

        fun atualizarLista() {
            area.removeAllViews()
            estado.text = if (pacotes.isEmpty()) "● Sem pacotes" else "● ${pacotes.size} pacotes"

            if (pacotes.isEmpty()) {
                area.addView(
                    txt("Nenhum pacote. Importa uma tabela ou adiciona um pacote.", 13f, lightBlue)
                )
            }

            pacotes.forEachIndexed { indice, pacote ->
                val linha = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    background = roundRect(cardNavy, borderBlue, 10)
                }

                val informacao = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(txt("${pacote.first} MT", 16f, white, true))
                    addView(txt("${pacote.second} MB", 13f, green))
                }
                linha.addView(informacao, LinearLayout.LayoutParams(0, -2, 1f))

                linha.addView(
                    smallActionBtn("Editar", cyan) { abrirEditor?.invoke(indice) }
                )
                linha.addView(
                    smallActionBtn(" X ", red) {
                        pacotes.removeAt(indice)
                        guardarPacotes()
                        atualizarLista()
                    }
                )

                val params = LinearLayout.LayoutParams(-1, -2)
                params.bottomMargin = dp(7)
                area.addView(linha, params)
            }

            val importar = TextView(this).apply {
                text = "Importar tabela"
                textSize = 16f
                setTextColor(Color.BLACK)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(17), 0, dp(17))
                background = roundRect(green, green, 18)
                setOnClickListener {
                    val entrada = EditText(this@MainActivity).apply {
                        hint = "Exemplo:\n10=450\n15=650\n20=900"
                        setTextColor(white)
                        setHintTextColor(lightBlue)
                        minLines = 5
                        gravity = Gravity.TOP
                        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    }

                    android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Importar pacotes")
                        .setMessage("Um pacote por linha: preço=MB")
                        .setView(entrada)
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton("Importar") { _, _ ->
                            var quantidade = 0
                            entrada.text.toString().lines().forEach { texto ->
                                val partes = texto.trim().split("=")
                                if (partes.size == 2) {
                                    val preco = partes[0].trim().toIntOrNull()
                                    val mb = partes[1].trim().toIntOrNull()
                                    if (preco != null && mb != null && preco > 0 && mb > 0) {
                                        pacotes.removeAll { it.first == preco }
                                        pacotes.add(preco to mb)
                                        quantidade++
                                    }
                                }
                            }
                            guardarPacotes()
                            atualizarLista()
                            Toast.makeText(this@MainActivity, "$quantidade pacotes importados", Toast.LENGTH_SHORT).show()
                        }
                        .show()
                }
            }
            area.addView(importar)

            val adicionar = TextView(this).apply {
                text = "+  Adicionar pacote manualmente"
                textSize = 15f
                setTextColor(green)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(17), 0, dp(17))
                background = roundRect(bgTop, green, 18)
                setOnClickListener { abrirEditor?.invoke(null) }
            }
            area.addView(adicionar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

            area.addView(
                txt("Custo por pacote (um por linha: preço=custo, ex.: 10=7)", 12f, lightBlue).apply {
                    setPadding(0, dp(15), 0, dp(6))
                }
            )

            val custos = EditText(this).apply {
                hint = "Ex: 10=7\n177=140"
                setTextColor(white)
                setHintTextColor(lightBlue)
                setText(prefs.getString("tabela_custos", "") ?: "")
                minLines = 4
                gravity = Gravity.TOP
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = roundRect(bgTop, borderBlue, 12)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE

                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        prefs.edit().putString("tabela_custos", s.toString()).apply()
                    }
                    override fun afterTextChanged(s: Editable?) {}
                })
            }
            area.addView(custos)

            area.addView(
                txt("Custo por GB para os pacotes que não estão acima (MT)", 12f, lightBlue).apply {
                    setPadding(0, dp(15), 0, dp(6))
                }
            )

            val custoGb = campo("Ex: 12", prefs.getString("tabela_custo_gb", "") ?: "")
            custoGb.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    prefs.edit().putString("tabela_custo_gb", s.toString()).apply()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
            area.addView(custoGb)
        }

        abrirEditor = { indice ->
            val precoCampo = campo("Preço em MT")
            val mbCampo = campo("Quantidade em MB")
            if (indice != null) {
                precoCampo.setText(pacotes[indice].first.toString())
                mbCampo.setText(pacotes[indice].second.toString())
            }
            val formulario = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(8))
                addView(precoCampo)
                addView(mbCampo)
            }
            android.app.AlertDialog.Builder(this)
                .setTitle(if (indice == null) "Adicionar pacote" else "Editar pacote")
                .setView(formulario)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar") { _, _ ->
                    val preco = precoCampo.text.toString().toIntOrNull()
                    val mb = mbCampo.text.toString().toIntOrNull()
                    if (preco != null && mb != null && preco > 0 && mb > 0) {
                        if (indice == null) pacotes.add(preco to mb) else pacotes[indice] = preco to mb
                        guardarPacotes()
                        atualizarLista()
                    } else {
                        Toast.makeText(
                            this@MainActivity,
                            "Introduz um preço e uma quantidade de MB válidos.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                .show()
        }

        titulo.setOnClickListener {
            tabelaExpandida = !tabelaExpandida
            area.visibility = if (tabelaExpandida) View.VISIBLE else View.GONE
            seta.text = if (tabelaExpandida) "⌃" else "⌄"
        }

        atualizarLista()
        content.addView(cartao)
    }
    
    // ============================================================
    // TELA DE PAGAMENTOS
    // ============================================================

    private fun telaPagamentos() {
        val prefs = preferencias
        var abaPagamentos = "Resumo & Histórico"

        fun decodificarPag(texto: String): String = try {
            String(Base64.decode(texto, Base64.DEFAULT), Charsets.UTF_8)
        } catch (_: Exception) { "" }

        fun codificarPag(texto: String): String =
            Base64.encodeToString(texto.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

        fun eMpesaPag(nome: String): Boolean =
            nome.lowercase(Locale.ROOT).let { it.contains("mpesa") || it.contains("m-pesa") }

        fun eEmolaPag(nome: String): Boolean =
            nome.lowercase(Locale.ROOT).let { it.contains("e-mola") || it.contains("emola") }

        fun estadoConfirmadoPag(estado: String): Boolean =
            estado.uppercase(Locale.ROOT) in listOf("CONFIRMADO", "CONFIRMADA", "RECEBIDO", "VERIFICADO", "PAGO")

        fun extrairNumeroPag(operadora: String, sms: String): String {
            if (sms.isBlank()) return ""
            if (eMpesaPag(operadora)) {
                return Regex("""de\s+(?:258)?((?:84|85)\d{7})""")
                    .find(sms)?.groupValues?.getOrNull(1) ?: ""
            }
            if (eEmolaPag(operadora)) {
                val conteudo = Regex(
                    """Conte[uú]do\s*:\s*(.*?)(?:\.?\s*(?:O seu novo saldo|Em caso de duvida|$))""",
                    RegexOption.IGNORE_CASE
                ).find(sms)?.groupValues?.getOrNull(1) ?: sms

                val candidatos = Regex("""(?:258)?(?:84|85|86|87)\d{7}""")
                    .findAll(conteudo)
                    .mapNotNull { res ->
                        val dig = res.value.filter { it.isDigit() }
                        when {
                            dig.length == 12 && dig.startsWith("258") -> dig.removePrefix("258")
                            dig.length == 9 -> dig
                            else -> null
                        }
                    }.distinct().toList()

                return if (candidatos.size == 1) candidatos.first() else ""
            }
            return ""
        }

        fun extrairRefPag(sms: String): String {
            if (sms.isBlank()) return ""
            Regex("""Confirmado\s+([A-Z0-9]+)\.""", RegexOption.IGNORE_CASE)
                .find(sms)?.groupValues?.getOrNull(1)?.let { if (it.isNotBlank()) return it }
            return Regex("""ID\s+Trans:\s*([A-Z0-9.]+)""", RegexOption.IGNORE_CASE)
                .find(sms)?.groupValues?.getOrNull(1) ?: ""
        }

        fun procurarPacotePag(valorStr: String): Int {
            val montante = valorStr.replace(",", ".").toDoubleOrNull() ?: return 0
            val tabela = prefs.getString("tabela_pacotes", "") ?: ""
            tabela.split(";").forEach { item ->
                val p = item.split(":")
                if (p.size == 2) {
                    val preco = p[0].toDoubleOrNull()
                    val megas = p[1].toIntOrNull()
                    if (preco != null && megas != null && abs(preco - montante) < 0.01) {
                        return megas
                    }
                }
            }
            return 0
        }

        fun abrirModalNovoComprovativo(onSalvo: () -> Unit) {
            val opCampo = EditText(this).apply {
                hint = "Operadora (M-Pesa ou E-Mola)"
                setTextColor(white)
                setHintTextColor(lightBlue)
                textSize = 14f
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundRect(bgTop, borderBlue, 10)
            }
            val valCampo = EditText(this).apply {
                hint = "Valor em MT (ex: 10)"
                setTextColor(white)
                setHintTextColor(lightBlue)
                textSize = 14f
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundRect(bgTop, borderBlue, 10)
            }
            val remCampo = EditText(this).apply {
                hint = "1 · Nome ou número do cliente"
                setTextColor(white)
                setHintTextColor(lightBlue)
                textSize = 14f
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundRect(bgTop, borderBlue, 10)
            }
            val smsCampo = EditText(this).apply {
                hint = "Cola aqui o SMS do comprovativo..."
                setTextColor(white)
                setHintTextColor(lightBlue)
                textSize = 13f
                minLines = 4
                gravity = Gravity.TOP
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundRect(bgTop, borderBlue, 10)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            }

            val form = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(10), dp(18), dp(6))
                addView(opCampo, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                addView(valCampo, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                addView(remCampo, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                addView(smsCampo)
            }

            android.app.AlertDialog.Builder(this)
                .setTitle("Novo Comprovativo")
                .setView(form)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar") { _, _ ->
                    val op = opCampo.text.toString().trim()
                    val montante = valCampo.text.toString().trim()
                    val pessoa = remCampo.text.toString().trim()
                    val sms = smsCampo.text.toString().trim()

                    if (op.isBlank() || montante.isBlank() || sms.isBlank()) {
                        Toast.makeText(this, "Preenche operadora, valor e SMS.", Toast.LENGTH_LONG).show()
                        return@setPositiveButton
                    }

                    val atual = prefs.getString("pag_historico", "") ?: ""
                    val novo = listOf(
                        System.currentTimeMillis().toString(),
                        op,
                        montante,
                        codificarPag(pessoa),
                        codificarPag(sms),
                        "PENDENTE"
                    ).joinToString("|")

                    prefs.edit()
                        .putString("pag_historico", if (atual.isBlank()) novo else "$novo\n$atual")
                        .apply()

                    Toast.makeText(this, "Comprovativo registado.", Toast.LENGTH_SHORT).show()
                    onSalvo()
                }
                .show()
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        topBar.addView(
            txt("‹", 28f, white, true).apply {
                setPadding(0, 0, dp(10), 0)
                setOnClickListener { navegarPara("Início") }
            }
        )

        val titCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(txt("Pagamentos", 20f, white, true))
            addView(txt("Gestão de recebimentos M-Pesa e E-Mola", 11f, lightBlue))
        }
        topBar.addView(titCol, LinearLayout.LayoutParams(0, -2, 1f))

        var mapaClienteAtivo = prefs.getBoolean("pag_mapa_cliente", true)
        val badgeMapa = pillBadge(
            if (mapaClienteAtivo) "◉ Mapa Cliente: ON" else "○ Mapa Cliente: OFF",
            if (mapaClienteAtivo) green else lightBlue,
            if (mapaClienteAtivo) greenBg else cardDark,
            if (mapaClienteAtivo) green else borderBlue
        ).apply {
            setOnClickListener {
                mapaClienteAtivo = !mapaClienteAtivo
                prefs.edit().putBoolean("pag_mapa_cliente", mapaClienteAtivo).apply()
                navegarPara("Pagamentos")
            }
        }
        topBar.addView(badgeMapa, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })

        topBar.addView(
            txt("↺", 20f, lightBlue, true).apply {
                setPadding(dp(4), dp(4), dp(4), dp(4))
                setOnClickListener { navegarPara("Pagamentos") }
            }
        )
        content.addView(topBar)

        if (mapaClienteAtivo) {
            val mapaCard = cardBox(cardDark, borderBlue).apply {
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val mapaTopo = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(8))
                addView(
                    txt("ONDE FICAM OS DADOS DO CLIENTE (1 → 6)", 10f, cyan, true),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                addView(txt("No modal e no histórico", 10f, lightBlue))
            }
            mapaCard.addView(mapaTopo)

            val itensMapa = listOf(
                "1" to "Nome",
                "2" to "Nr",
                "3" to "Pacote",
                "4" to "Referência",
                "5" to "Hora",
                "6" to "Data"
            )

            for (linhaIdx in 0..1) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    if (linhaIdx == 0) setPadding(0, 0, 0, dp(6))
                }
                for (colIdx in 0..2) {
                    val (num, rotulo) = itensMapa[linhaIdx * 3 + colIdx]
                    val pill = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(8), dp(6), dp(8), dp(6))
                        background = roundRect(cardNavy, borderBlue, 10)

                        addView(
                            txt(num, 10f, white, true).apply {
                                gravity = Gravity.CENTER
                                background = oval(
                                    if (num.toInt() % 2 == 1) green else cyan,
                                    Color.TRANSPARENT
                                )
                            },
                            LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(6) }
                        )
                        addView(txt(rotulo, 11f, white, true))
                    }
                    row.addView(
                        pill,
                        LinearLayout.LayoutParams(0, -2, 1f).apply {
                            if (colIdx > 0) leftMargin = dp(6)
                        }
                    )
                }
                mapaCard.addView(row)
            }
            content.addView(mapaCard)
        }

        val tabsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(12))
        }

        val btnResumoTab = TextView(this).apply {
            text = "Resumo & Histórico"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(11), dp(8), dp(11))
        }

        val btnConfigTab = TextView(this).apply {
            text = "Configurações"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(11), dp(8), dp(11))
        }

        tabsRow.addView(btnResumoTab, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        tabsRow.addView(btnConfigTab, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        content.addView(tabsRow)

        val containerAba = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(containerAba)

        fun atualizarEstiloTabs() {
            val resumoAtivo = abaPagamentos == "Resumo & Histórico"
            btnResumoTab.setTextColor(if (resumoAtivo) Color.BLACK else lightBlue)
            btnResumoTab.background = roundRect(
                if (resumoAtivo) green else cardDark,
                if (resumoAtivo) green else borderBlue,
                12
            )
            btnConfigTab.setTextColor(if (!resumoAtivo) Color.BLACK else lightBlue)
            btnConfigTab.background = roundRect(
                if (!resumoAtivo) green else cardDark,
                if (!resumoAtivo) green else borderBlue,
                12
            )
        }

        fun renderizarAbaConfiguracoes() {
            containerAba.removeAllViews()

            val mpNumCampo = EditText(this).apply {
                hint = "Ex: 84xxxxxxx"
                setText(prefs.getString("pag_mpesa_numero", "") ?: "")
                setTextColor(white)
                setHintTextColor(lightBlue)
                textSize = 14f
                inputType = InputType.TYPE_CLASS_PHONE
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundRect(bgTop, borderBlue, 10)
            }
            val mpNomeCampo = EditText(this).apply {
                hint = "Nome registado na conta"
                setText(prefs.getString("pag_mpesa_nome", "") ?: "")
                setTextColor(white)
                setHintTextColor(lightBlue)
                textSize = 14f
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundRect(bgTop, borderBlue, 10)
            }
            val emNumCampo = EditText(this).apply {
                hint = "Ex: 86xxxxxxx"
                setText(prefs.getString("pag_emola_numero", "") ?: "")
                setTextColor(white)
                setHintTextColor(lightBlue)
                textSize = 14f
                inputType = InputType.TYPE_CLASS_PHONE
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundRect(bgTop, borderBlue, 10)
            }
            val emNomeCampo = EditText(this).apply {
                hint = "Nome registado na conta"
                setText(prefs.getString("pag_emola_nome", "") ?: "")
                setTextColor(white)
                setHintTextColor(lightBlue)
                textSize = 14f
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundRect(bgTop, borderBlue, 10)
            }

            val dadosCard = cardBox(cardDark, borderBlue)
            val topoDados = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(txt("DADOS DAS OPERADORAS", 14f, white, true), LinearLayout.LayoutParams(0, -2, 1f))
                addView(
                    smallActionBtn("Guardar", green) {
                        prefs.edit()
                            .putString("pag_mpesa_numero", mpNumCampo.text.toString().trim())
                            .putString("pag_mpesa_nome", mpNomeCampo.text.toString().trim())
                            .putString("pag_emola_numero", emNumCampo.text.toString().trim())
                            .putString("pag_emola_nome", emNomeCampo.text.toString().trim())
                            .apply()
                        Toast.makeText(this@MainActivity, "Dados das operadoras guardados.", Toast.LENGTH_SHORT).show()
                    },
                    LinearLayout.LayoutParams(dp(82), dp(34))
                )
            }
            dadosCard.addView(topoDados)
            dadosCard.addView(
                txt("Configura os números que recebem os pagamentos.", 12f, lightBlue).apply {
                    setPadding(0, dp(2), 0, dp(12))
                }
            )

            val blocoMpesa = cardBox(cardNavy, green).apply {
                addView(txt("M-PESA", 12f, green, true).apply { setPadding(0, 0, 0, dp(8)) })
                addView(mpNumCampo, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                addView(mpNomeCampo)
            }
            dadosCard.addView(blocoMpesa)

            val blocoEmola = cardBox(cardNavy, cyan).apply {
                addView(txt("E-MOLA", 12f, cyan, true).apply { setPadding(0, 0, 0, dp(8)) })
                addView(emNumCampo, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                addView(emNomeCampo)
            }
            dadosCard.addView(blocoEmola)
            containerAba.addView(dadosCard)

            val vincCard = cardBox(cardDark, borderBlue)
            vincCard.addView(txt("VERIFICAÇÃO AUTOMÁTICA", 14f, white, true))
            vincCard.addView(
                txt("Estado de ligação das contas de pagamento.", 12f, lightBlue).apply {
                    setPadding(0, dp(2), 0, dp(10))
                }
            )

            fun addLinhaVinc(nome: String, chaveVinc: String, campoNum: EditText, cor: Int) {
                val ligado = prefs.getBoolean(chaveVinc, false)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(8), 0, dp(8))
                }
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(txt(nome, 14f, white, true))
                    addView(
                        txt(
                            if (ligado) "● Vinculado" else "● Não vinculado",
                            12f,
                            if (ligado) green else yellow
                        )
                    )
                }
                val btn = smallActionBtn(if (ligado) "Desvincular" else "Vincular", if (ligado) red else cor) {
                    if (ligado) {
                        prefs.edit().putBoolean(chaveVinc, false).apply()
                        renderizarAbaConfiguracoes()
                    } else {
                        val dig = campoNum.text.toString().filter { it.isDigit() }
                        val smsOk = checkSelfPermission(Manifest.permission.RECEIVE_SMS) ==
                            PackageManager.PERMISSION_GRANTED
                        if (dig.length < 9) {
                            Toast.makeText(this, "Preenche o número de $nome primeiro.", Toast.LENGTH_LONG).show()
                        } else if (!smsOk) {
                            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECEIVE_SMS), 1001)
                        } else {
                            prefs.edit()
                                .putString(if (nome.startsWith("M")) "pag_mpesa_numero" else "pag_emola_numero", dig)
                                .putBoolean(chaveVinc, true)
                                .apply()
                            Toast.makeText(this, "$nome vinculado.", Toast.LENGTH_SHORT).show()
                            renderizarAbaConfiguracoes()
                        }
                    }
                }
                row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(btn, LinearLayout.LayoutParams(dp(96), dp(34)))
                vincCard.addView(row)
            }

            addLinhaVinc("M-Pesa", "pag_mpesa_vinculado", mpNumCampo, green)
            addLinhaVinc("E-Mola", "pag_emola_vinculado", emNumCampo, cyan)
            containerAba.addView(vincCard)

            val optCard = cardBox(cardDark, borderBlue)
            optCard.addView(txt("OPÇÕES AUTOMÁTICAS", 14f, white, true))
            optCard.addView(
                txt("Define como o sistema deverá trabalhar.", 12f, lightBlue).apply {
                    setPadding(0, dp(2), 0, dp(10))
                }
            )

            fun addSwitchOpt(titulo: String, desc: String, chave: String) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(8), 0, dp(8))
                }
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(txt(titulo, 13f, white, true))
                    addView(txt(desc, 11f, lightBlue))
                }
                row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(Switch(this).apply {
                    isChecked = prefs.getBoolean(chave, false)
                    setOnCheckedChangeListener { _, marcado ->
                        prefs.edit().putBoolean(chave, marcado).apply()
                    }
                })
                optCard.addView(row)
            }

            addSwitchOpt("Confirmar número de destino", "Verificar o número indicado no pagamento.", "pag_confirmar_destino")
            addSwitchOpt("Processar E-Mola pelo conteúdo", "Ler número destino no conteúdo do SMS.", "pag_emola_conteudo")
            addSwitchOpt("SMS de recuperação", "Usar SMS quando não houver confirmação.", "pag_sms_resgate")
            containerAba.addView(optCard)
        }

        fun renderizarAbaResumoHistorico() {
            containerAba.removeAllViews()

            val registos = (prefs.getString("pag_historico", "") ?: "")
                .lines()
                .filter { it.isNotBlank() }
                .toMutableList()

            var totalConfirmado = 0.0
            var totalMpesa = 0.0
            var totalEmola = 0.0

            registos.forEach { reg ->
                val p = reg.split("|")
                if (p.size >= 6) {
                    val valNum = p[2].replace(",", ".").toDoubleOrNull() ?: 0.0
                    val est = p[5].uppercase(Locale.ROOT)
                    if (estadoConfirmadoPag(est) || est == "RESOLVIDO") {
                        totalConfirmado += valNum
                        if (eMpesaPag(p[1])) totalMpesa += valNum
                        if (eEmolaPag(p[1])) totalEmola += valNum
                    }
                }
            }

            val statsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(8))
            }

            fun statCard(icone: String, titulo: String, valorStr: String, corValor: Int): LinearLayout {
                return cardBox(cardDark, borderBlue).apply {
                    setPadding(dp(10), dp(12), dp(10), dp(12))
                    addView(
                        txt(icone, 13f, corValor, true).apply {
                            gravity = Gravity.CENTER
                            background = roundRect(cardNavy, borderBlue, 8)
                            setPadding(dp(8), dp(4), dp(8), dp(4))
                        },
                        LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(8) }
                    )
                    addView(txt(titulo, 11f, lightBlue))
                    addView(
                        txt(valorStr, 15f, corValor, true).apply { setPadding(0, dp(4), 0, 0) }
                    )
                }
            }

            statsRow.addView(
                statCard("▤", "Total Confirmado", "${totalConfirmado.toInt()} MT", green),
                LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) }
            )
            statsRow.addView(
                statCard("📱", "M-Pesa", "${totalMpesa.toInt()} MT", white),
                LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(2); rightMargin = dp(2) }
            )
            statsRow.addView(
                statCard("💳", "E-Mola", "${totalEmola.toInt()} MT", white),
                LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(4) }
            )
            containerAba.addView(statsRow)

            val buscaCard = cardBox(cardDark, borderBlue)
            val campoBusca = EditText(this).apply {
                hint = "⌕  Pesquisar nome, número ou referência..."
                setTextColor(white)
                setHintTextColor(lightBlue)
                textSize = 13f
                isSingleLine = true
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundRect(bgTop, borderBlue, 12)
            }
            
            

buscaCard.addView(campoBusca, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

var filtroSelecionado = "Todos"
var limiteVisivel = 30
val filtrosRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
val listaItens = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

val btnsFiltro = mutableMapOf<String, TextView>()
fun atualizarListaComprovativos() {
    listaItens.removeAllViews()
    btnsFiltro.forEach { (nome, b) ->
        val sel = nome == filtroSelecionado
        b.setTextColor(if (sel) white else lightBlue)
        b.background = roundRect(
            if (sel) Color.rgb(34, 46, 66) else bgTop,
            if (sel) cyan else borderBlue,
            10
        )
    }

    val q = campoBusca.text.toString().trim().lowercase(Locale.ROOT)
    val filtrados = registos.filter { reg ->
        val p = reg.split("|")
        if (p.size < 6) false
        else {
            val op = p[1]
            val pessoa = decodificarPag(p[3])
            val sms = decodificarPag(p[4])
            val num = extrairNumeroPag(op, sms)
            val ref = extrairRefPag(sms)

            val okF = when (filtroSelecionado) {
                "M-Pesa" -> eMpesaPag(op)
                "E-Mola" -> eEmolaPag(op)
                else -> true
            }
            val okB = q.isBlank() ||
                pessoa.lowercase(Locale.ROOT).contains(q) ||
                op.lowercase(Locale.ROOT).contains(q) ||
                sms.lowercase(Locale.ROOT).contains(q) ||
                p[2].lowercase(Locale.ROOT).contains(q) ||
                num.contains(q) ||
                ref.lowercase(Locale.ROOT).contains(q)
            okF && okB
        }
    }

    if (filtrados.isEmpty()) {
        val vazioBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(24), dp(12), dp(20))
        }
        vazioBox.addView(
            txt("🧾", 24f, lightBlue).apply {
                gravity = Gravity.CENTER
                background = roundRect(cardNavy, borderBlue, 12)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
        )
        vazioBox.addView(
            txt("Nenhum comprovativo encontrado", 14f, white, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(4))
            }
        )
        vazioBox.addView(
            txt("Os comprovativos recebidos aparecerão aqui", 12f, lightBlue).apply {
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(14))
            }
        )
        vazioBox.addView(
            smallActionBtn("✦ Carregar Exemplo", cyan) {
                val exemplo = listOf(
                    System.currentTimeMillis().toString(),
                    "M-Pesa",
                    "10",
                    codificarPag("Cliente Teste (841234567)"),
                    codificarPag("Confirmado MP123456. Recebeu 10.00MT de 841234567."),
                    "PENDENTE"
                ).joinToString("|")
                prefs.edit().putString("pag_historico", exemplo).apply()
                renderizarAbaResumoHistorico()
            },
            LinearLayout.LayoutParams(dp(168), dp(36))
        )
        listaItens.addView(vazioBox)
    } else {
        filtrados.take(limiteVisivel).forEach { reg ->
            val p = reg.split("|")
            val idReg = p[0]
            val op = p[1]
            val valStr = p[2]
            val pessoa = decodificarPag(p[3])
            val sms = decodificarPag(p[4])
            val est = p[5].uppercase(Locale.ROOT)
            val num = extrairNumeroPag(op, sms).ifBlank {
                pessoa.filter { it.isDigit() }.takeIf { it.length >= 9 } ?: ""
            }
            val mb = procurarPacotePag(valStr)
            val ref = extrairRefPag(sms)

            val cardItem = cardBox(cardNavy, borderBlue)
            cardItem.addView(
                txt(
                    "${op.uppercase(Locale.ROOT)} · $valStr MT · $est",
                    13f,
                    if (estadoConfirmadoPag(est)) green else yellow,
                    true
                )
            )
            cardItem.addView(txt("1 Nome: ${pessoa.ifBlank { "—" }} · 2 Nr: ${num.ifBlank { "—" }}", 11f, white))
            cardItem.addView(txt("3 Pacote: ${if (mb > 0) "$mb MB" else "—"} · 4 Ref: ${ref.ifBlank { "—" }}", 11f, lightBlue))

            if (est == "PENDENTE") {
                val acoes = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(8), 0, 0)
                }
                acoes.addView(
                    smallActionBtn("✓ Confirmar", green) {
                        val idx = registos.indexOfFirst { it.startsWith("$idReg|") }
                        if (idx >= 0) {
                            val cols = registos[idx].split("|").toMutableList()
                            if (cols.size >= 6) {
                                cols[5] = "CONFIRMADO"
                                registos[idx] = cols.joinToString("|")
                                prefs.edit().putString("pag_historico", registos.joinToString("\n")).apply()
                                renderizarAbaResumoHistorico()
                            }
                        }
                    },
                    LinearLayout.LayoutParams(0, dp(32), 1f).apply { rightMargin = dp(4) }
                )
                if (num.length >= 9 && mb >= 100) {
                    acoes.addView(
                        smallActionBtn("➤ Enviar ${mb}MB", cyan) {
                            val idx = registos.indexOfFirst { it.startsWith("$idReg|") }
                            if (idx >= 0) {
                                val cols = registos[idx].split("|").toMutableList()
                                if (cols.size >= 6) {
                                    cols[5] = "RESOLVIDO"
                                    registos[idx] = cols.joinToString("|")
                                    prefs.edit().putString("pag_historico", registos.joinToString("\n")).apply()
                                }
                            }
                            despacharDoPagamento(num, mb)
                        },
                        LinearLayout.LayoutParams(0, dp(32), 1f).apply { leftMargin = dp(4) }
                    )
                }
                cardItem.addView(acoes)
            }
            listaItens.addView(cardItem)
        }

        val restantes = filtrados.size - limiteVisivel
        if (restantes > 0) {
            val btnMostrarMais = TextView(this).apply {
                text = "Mostrar mais ($restantes restantes)"
                textSize = 13f
                setTextColor(cyan)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = roundRect(bgTop, cyan, 12)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener {
                    limiteVisivel += 30
                    atualizarListaComprovativos()
                }
            }
            listaItens.addView(
                btnMostrarMais,
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            )
        }
    }
}

listOf("Todos", "M-Pesa", "E-Mola").forEach { nome ->
    val b = TextView(this).apply {
        text = nome
        textSize = 11f
        setTypeface(null, Typeface.BOLD)
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(7), dp(10), dp(7))
        setOnClickListener {
            filtroSelecionado = nome
            limiteVisivel = 30
            atualizarListaComprovativos()
        }
    }
    btnsFiltro[nome] = b
    filtrosRow.addView(
        b,
        LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) }
    )
}
buscaCard.addView(filtrosRow)
containerAba.addView(buscaCard)

val histCard = cardBox(cardDark, borderBlue)
val histTopo = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

val hCol = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    addView(txt("Histórico de Recebimentos", 15f, white, true))
    addView(txt("${registos.size} comprovativos", 11f, lightBlue))
}
histTopo.addView(hCol, LinearLayout.LayoutParams(0, -2, 1f))

histTopo.addView(
    txt("⋮", 18f, lightBlue, true).apply {
        setPadding(dp(8), dp(4), dp(4), dp(4))
        setOnClickListener {
            prefs.edit().putString("pag_historico", "").apply()
            Toast.makeText(this@MainActivity, "Histórico limpo.", Toast.LENGTH_SHORT).show()
            renderizarAbaResumoHistorico()
        }
    }
)

histCard.addView(histTopo)
histCard.addView(listaItens)

val btnNovo = TextView(this).apply {
    text = "+  Novo Comprovativo"
    textSize = 14f
    setTextColor(Color.BLACK)
    setTypeface(null, Typeface.BOLD)
    gravity = Gravity.CENTER
    setPadding(dp(18), dp(13), dp(18), dp(13))
    background = roundRect(green, green, 24)
    setOnClickListener {
        abrirModalNovoComprovativo { renderizarAbaResumoHistorico() }
    }
}
histCard.addView(
    btnNovo,
    LinearLayout.LayoutParams(-2, -2).apply {
        gravity = Gravity.END
        topMargin = dp(10)
    }
)
containerAba.addView(histCard)

campoBusca.addTextChangedListener(object : TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
        limiteVisivel = 30
        atualizarListaComprovativos()
    }
    override fun afterTextChanged(s: Editable?) {}
})

atualizarListaComprovativos()
}

fun selecionarAbaPagamentos(nome: String) {
    abaPagamentos = nome
    atualizarEstiloTabs()
    if (nome == "Configurações") {
        renderizarAbaConfiguracoes()
    } else {
        renderizarAbaResumoHistorico()
    }
}

btnResumoTab.setOnClickListener { selecionarAbaPagamentos("Resumo & Histórico") }
btnConfigTab.setOnClickListener { selecionarAbaPagamentos("Configurações") }

selecionarAbaPagamentos("Resumo & Histórico")
}        
    // ============================================================
    // 10. BARRA DE NAVEGAÇÃO
    // ============================================================
        
    private fun renderizarBarraInferior() {
    navBar.removeAllViews()

        val abas = listOf(
        "Início" to "⌂",
        "Conexão" to "⇄",
        "Config" to "⚙"
    )


    abas.forEach { (nome, icone) ->
        val selecionada = nome == abaAtual

        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(2), dp(4), dp(2), dp(4))

            if (selecionada) {
                background = roundRect(
                    Color.rgb(12, 46, 98),
                    cyan,
                    12
                )
            }

            addView(
                txt(
                    icone,
                    16f,
                    if (selecionada) cyan else lightBlue,
                    true
                ).apply {
                    gravity = Gravity.CENTER
                }
            )

            addView(
                txt(
                    nome,
                    10f,
                    if (selecionada) cyan else lightBlue,
                    selecionada
                ).apply {
                    gravity = Gravity.CENTER
                }
            )

            setOnClickListener {
                navegarPara(nome)
            }
        }

        navBar.addView(
            item,
            LinearLayout.LayoutParams(0, -1, 1f).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            }
        )
    }
}

    // ============================================================
    // 11. LINHA DO HISTÓRICO
    // ============================================================

    private fun buildTransacaoRow(item: TransacaoConcluida): LinearLayout {
        val entregue = item.status == "Entregue"
        val incerto = item.status == "Incerto"

        val statusText = when {
            entregue -> "✓ Entregue"
            incerto -> "● Incerto"
            else -> "✕ Falhou"
        }

        val corEstado = when {
            entregue -> green
            incerto -> yellow
            else -> red
        }

        val fundoEstado = when {
            entregue -> greenBg
            incerto -> Color.rgb(55, 43, 12)
            else -> Color.rgb(65, 18, 26)
        }

        return cardBox(cardDark, borderBlue).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL

            val icon = txt(
                when {
                    entregue -> "✓"
                    incerto -> "●"
                    else -> "✕"
                },
                14f,
                corEstado,
                true
            ).apply {
                gravity = Gravity.CENTER
                background = oval(fundoEstado, corEstado)
            }

            addView(icon, LinearLayout.LayoutParams(dp(36), dp(36)))
val meio = LinearLayout(this@MainActivity).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(10), 0, 0, 0)

    addView(txt(item.numeroCliente, 15f, white, true))

    addView(
        txt("${item.hora} · ${item.simInfo}", 11f, lightBlue)
    )

    addView(
        txt(
            if (item.saldoAntes >= 0)
                "Saldo antes: ${item.saldoAntes} MB"
            else
                "Saldo antes: -",
            11f,
            lightBlue
        )
    )
}

            addView(meio, LinearLayout.LayoutParams(0, -2, 1f))

            val direita = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                addView(txt("${item.megas} MB", 13f, cyan, true))
                addView(pillBadge(statusText, corEstado, fundoEstado, corEstado))
            }

            addView(direita)
        }
    }

    // ============================================================
    // 12. CONTADORES DIÁRIOS DOS SIMs
    // ============================================================

    private fun carregarContadores() {
        sim1Usados = preferencias.getInt("sim1_usados", 0)
        sim2Usados = preferencias.getInt("sim2_usados", 0)
        simSelecionado = preferencias.getInt("sim_selecionado", 1).coerceIn(1, 2)
    }

    private fun guardarContadores() {
        preferencias.edit()
            .putInt("sim1_usados", sim1Usados)
            .putInt("sim2_usados", sim2Usados)
            .putString("data_contadores", dataHoje())
            .apply()
    }

    private fun verificarNovoDia() {
        val dataGuardada = preferencias.getString("data_contadores", "")
        val hoje = dataHoje()

        if (dataGuardada != hoje) {
            sim1Usados = 0
            sim2Usados = 0
            guardarContadores()
        }
    }

    private fun dataHoje(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    }

    // ============================================================
    // 13. COMPONENTE DO CÍRCULO DE PROGRESSO
    // ============================================================

    private inner class RingProgressView(
        context: Context,
        private val percentagem: Float,
        private val valorPrincipal: String,
        private val textoInferior: String
    ) : View(context) {

        private val paintFundo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(9).toFloat()
            color = Color.rgb(14, 52, 118)
        }

        private val paintProgresso = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(9).toFloat()
            strokeCap = Paint.Cap.ROUND
            color = cyan
        }

        private val paintTracos = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(4).toFloat()
            strokeCap = Paint.Cap.ROUND
            color = cyan
            pathEffect = android.graphics.DashPathEffect(
                floatArrayOf(dp(2).toFloat(), dp(5).toFloat()),
                0f
            )
        }

        private val paintValor = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = white
            textSize = dp(19).toFloat()
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }

        private val paintTexto = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lightBlue
            textSize = dp(11).toFloat()
            textAlign = Paint.Align.CENTER
        }

        private var angulo = 0f
        private var animacao: android.animation.ValueAnimator? = null

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()

            animacao = android.animation.ValueAnimator.ofFloat(0f, 360f).apply {
                duration = 6000
                repeatCount = android.animation.ValueAnimator.INFINITE
                interpolator = android.view.animation.LinearInterpolator()

                addUpdateListener {
                    angulo = it.animatedValue as Float
                    invalidate()
                }

                start()
            }
        }

        override fun onDetachedFromWindow() {
            animacao?.cancel()
            animacao = null
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            val tamanho = width.coerceAtMost(height).toFloat()
            val centro = tamanho / 2f

            val raioExterior = tamanho / 2f - dp(5).toFloat()

            canvas.save()
            canvas.rotate(angulo, centro, centro)

            canvas.drawCircle(
                centro,
                centro,
                raioExterior,
                paintTracos
            )

            canvas.restore()

            val padding = dp(12).toFloat()
            val rect = RectF(
                padding,
                padding,
                tamanho - padding,
                tamanho - padding
            )

            canvas.drawArc(rect, 0f, 360f, false, paintFundo)
            canvas.drawArc(rect, -90f, 360f * percentagem, false, paintProgresso)

            canvas.drawText(
                valorPrincipal,
                centro,
                centro + dp(2),
                paintValor
            )

            canvas.drawText(
                textoInferior,
                centro,
                centro + dp(18),
                paintTexto
            )
        }
    }

    // ============================================================
    // 14. HELPERS VISUAIS E ACESSIBILIDADE
    // ============================================================

    private fun acessibilidadeAtiva(): Boolean {
        return try {
            val habilitados = Settings.Secure.getString(
                contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false

            val curto = "$packageName/.UssdAccessibilityService"
            val longo = "$packageName/$packageName.UssdAccessibilityService"

            habilitados
                .split(':')
                .map { it.trim() }
                .any { entrada ->
                    entrada.equals(curto, ignoreCase = true) ||
                        entrada.equals(longo, ignoreCase = true) ||
                        entrada.endsWith(".UssdAccessibilityService", ignoreCase = true)
                }
        } catch (_: Exception) {
            false
        }
    }

    private fun espacoTopoBarraStatus(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        val alturaStatus = if (id > 0) resources.getDimensionPixelSize(id) else dp(24)
        return alturaStatus + dp(14)
    }

    private fun abrirDefinicoesAcessibilidade() {
        try {
            startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            Toast.makeText(
                this,
                "Não foi possível abrir as definições de acessibilidade.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun sectionHeaderWithTrash(
        titulo: String,
        quantidade: Int,
        onLimparClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(8))

            addView(
                View(this@MainActivity).apply { setBackgroundColor(borderBlue) },
                LinearLayout.LayoutParams(dp(2), dp(14)).apply { rightMargin = dp(8) }
            )
            addView(txt(titulo, 11f, lightBlue, true), LinearLayout.LayoutParams(0, -2, 1f))

            val badge = txt("$quantidade", 11f, white, true).apply {
                gravity = Gravity.CENTER
                background = oval(cardDark, borderBlue)
            }
            addView(badge, LinearLayout.LayoutParams(dp(26), dp(26)).apply { rightMargin = dp(8) })

            val btnLixo = txt("🗑", 15f, lightBlue, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(2), dp(4), dp(2))
                setOnClickListener { onLimparClick() }
            }
            addView(btnLixo)
        }
    }

    private fun dp(valor: Int): Int {
        return (valor * resources.displayMetrics.density).toInt()
    }

    private fun cardBox(corFundo: Int, corBorda: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
            background = roundRect(corFundo, corBorda, 14)
        }
    }

    private fun smallActionBtn(texto: String, cor: Int, acao: () -> Unit): TextView {
        return TextView(this).apply {
            text = texto
            textSize = 11f
            setTextColor(cor)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundRect(Color.rgb(8, 22, 48), cor, 10)
            setOnClickListener { acao() }
        }
    }

    private fun pillBadge(texto: String, corTexto: Int, corFundo: Int, corBorda: Int): TextView {
        return TextView(this).apply {
            this.text = texto
            textSize = 10f
            setTextColor(corTexto)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = roundRect(corFundo, corBorda, 20)
        }
    }

    private fun roundRect(corFundo: Int, corBorda: Int, raioDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(corFundo)
            cornerRadius = dp(raioDp).toFloat()
            setStroke(dp(1), corBorda)
        }
    }

    private fun oval(corFundo: Int, corBorda: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(corFundo)
            setStroke(dp(1), corBorda)
        }
    }

    private fun txt(texto: String, tamanho: Float, cor: Int, negrito: Boolean = false): TextView {
        return TextView(this).apply {
            text = texto
            textSize = tamanho
            setTextColor(cor)
            if (negrito) setTypeface(null, Typeface.BOLD)
        }
    }
}
