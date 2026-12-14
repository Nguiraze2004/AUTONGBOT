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
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

// ============================================================
// 1. MODELOS
// ============================================================

data class PedidoFila(
    val id: String,
    val numeroCliente: String,
    val megas: Int,
    val hora: String,
    val origemRemota: String? = null
)

data class TransacaoConcluida(
    val numeroCliente: String,
    val megas: Int,
    val valorMT: Int,
    val hora: String,
    val simInfo: String,
    val status: String // Entregue, Falhou ou Incerto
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
// 2. ACTIVITY PRINCIPAL
// ============================================================

class MainActivity : Activity() {

    // -------------------- CORES --------------------

    private val bgTop = Color.rgb(5, 9, 16)
    private val bgBot = Color.rgb(5, 9, 16)
    private val cardNavy = Color.rgb(14, 20, 30)
    private val cardDark = Color.rgb(12, 18, 27)
    private val borderBlue = Color.rgb(29, 40, 55)

    private val cyan = Color.rgb(65, 133, 245)
    private val green = Color.rgb(48, 198, 128)
    private val greenBg = Color.rgb(13, 49, 39)
    private val yellow = Color.rgb(244, 185, 55)
    private val red = Color.rgb(235, 70, 75)

    private val white = Color.WHITE
    private val lightBlue = Color.rgb(151, 161, 177)

    // -------------------- ELEMENTOS PRINCIPAIS --------------------

    private lateinit var content: LinearLayout
    private lateinit var navBar: LinearLayout

    private var abaAtual = "Início"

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
            }
            json.put(item)
        }

        preferencias.edit()
            .putString("fila_pedidos", json.toString())
            .commit()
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
                        origemRemota = item.optString("origemRemota").ifBlank { null }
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
                .commit()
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
            .commit()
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
        resolverSimAutomaticoComFallback(notificarServico = false)
        sincronizarExecutoresComEstado()
    }

    private fun obterSimVisivelNaUi(): Int {
        val limite = limiteDiarioSim
        if (preferencias.getBoolean("modo_sim_manual", false)) {
            val manual = preferencias.getInt("sim_manual", 1).coerceIn(1, 2)
            val usadosManual = if (manual == 1) sim1Usados else sim2Usados
            if (usadosManual < limite) return manual
            val outro = if (manual == 1) 2 else 1
            return if ((if (outro == 1) sim1Usados else sim2Usados) < limite) outro else manual
        }
        return when {
            sim1Usados < limite -> 1
            sim2Usados < limite -> 2
            else -> simSelecionado.coerceIn(1, 2)
        }
    }

    private fun resolverSimAutomaticoComFallback(notificarServico: Boolean = false): Int {
        val limite = limiteDiarioSim
        val manualAtivo = preferencias.getBoolean("modo_sim_manual", false)

        val simEscolhido = if (manualAtivo) {
            val manual = preferencias.getInt("sim_manual", 1).coerceIn(1, 2)
            val usadosManual = if (manual == 1) sim1Usados else sim2Usados
            if (usadosManual < limite) {
                manual
            } else {
                val outro = if (manual == 1) 2 else 1
                val usadosOutro = if (outro == 1) sim1Usados else sim2Usados
                if (usadosOutro < limite) {
                    preferencias.edit()
                        .putBoolean("modo_sim_manual", false)
                        .putInt("sim_manual", outro)
                        .putInt("sim_selecionado", outro)
                        .commit()
                    outro
                } else {
                    manual
                }
            }
        } else {
            when {
                sim1Usados < limite -> 1
                sim2Usados < limite -> 2
                else -> simSelecionado.coerceIn(1, 2)
            }
        }

        val mudou = simSelecionado != simEscolhido
        simSelecionado = simEscolhido
        preferencias.edit()
            .putInt("sim_selecionado", simEscolhido)
            .commit()

        sincronizarExecutoresComEstado()

        if (notificarServico && mudou && !manualAtivo) {
            val intent = Intent(this, FilaExecutorService::class.java).apply {
                action = FilaExecutorService.ACTION_SIM_AUTOMATICO
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
            } catch (e: Exception) {
                Log.e("NGUIRAZE_FILA", "Erro ao notificar modo automático ao serviço", e)
            }
        }

        return simEscolhido
    }

    private fun definirSimManualNaUi(slot: Int) {
        val escolhido = slot.coerceIn(1, 2)
        preferencias.edit()
            .putBoolean("modo_sim_manual", true)
            .putInt("sim_manual", escolhido)
            .putInt("sim_selecionado", escolhido)
            .commit()

        simSelecionado = escolhido
        sincronizarExecutoresComEstado()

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
                .commit()
        }

    private var sim1Usados = 0
    private var sim2Usados = 0

    private var limiteDiarioSim: Int
        get() = preferencias.getInt("limite_diario_sim", 10).coerceIn(1, 100)
        set(valor) {
            preferencias.edit()
                .putInt("limite_diario_sim", valor.coerceIn(1, 100))
                .commit()
        }

    private var filtroConclusao = "Todos"
    private var filaPausada: Boolean
        get() = preferencias.getBoolean("fila_pausada", false)
        set(valor) {
            preferencias.edit()
                .putBoolean("fila_pausada", valor)
                .commit()
        }

    private var metaGb: Int
        get() = preferencias.getInt("meta_gb", 10)
        set(valor) {
            preferencias.edit()
                .putInt("meta_gb", valor.coerceAtLeast(1))
                .commit()
        }

    private var custoPorGb: Double
        get() = preferencias.getFloat("custo_por_gb", 15f).toDouble()
        set(valor) {
            preferencias.edit()
                .putFloat("custo_por_gb", valor.coerceAtLeast(0.0).toFloat())
                .commit()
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
                .commit()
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
                }
                "com.nguiraze.net.USSD_TERMINADO",
                FilaExecutorService.ACTION_ESTADO_ATUALIZADO -> {
                    sincronizarEstadoCompleto()
                }
            }

            if (::content.isInitialized) {
                navegarPara(abaAtual)
            }
        }
    }

    // ============================================================
    // 3. INICIALIZAÇÃO
    // ============================================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
            setBackgroundColor(Color.rgb(6, 16, 40))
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
        val dados = preferencias.getString("historico_transferencias", "") ?: ""

        concluidos.clear()

        if (dados.isBlank()) return

        dados.lines().forEach { linha ->
            val partes = linha.split("|")

            if (partes.size >= 6) {
                concluidos.add(
                    TransacaoConcluida(
                        numeroCliente = partes[0],
                        megas = partes[1].toIntOrNull() ?: 0,
                        valorMT = partes[2].toIntOrNull() ?: 0,
                        hora = partes[3],
                        simInfo = partes[4],
                        status = partes[5]
                    )
                )
            }
        }
    }

    private fun guardarHistoricoTransferencias() {
        val brutoAnterior = preferencias.getString("historico_transferencias", "") ?: ""
        val mapaMetaAnterior = mutableMapOf<String, Pair<String, String>>()
        if (brutoAnterior.isNotBlank()) {
            brutoAnterior.lines().forEach { l ->
                val p = l.split("|")
                if (p.size >= 6) {
                    val chave = "${p[0]}|${p[1]}|${p[3]}|${p[5]}"
                    val dataAnt = if (p.size >= 7) p[6].trim() else ""
                    val custoAnt = if (p.size >= 8) p[7].trim() else ""
                    mapaMetaAnterior[chave] = dataAnt to custoAnt
                }
            }
        }

        val hojeStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val custoAtualStr = custoPorGb.toString()

        val dados = concluidos.joinToString("\n") { item ->
            val chave = "${item.numeroCliente}|${item.megas}|${item.hora}|${item.status}"
            val anterior = mapaMetaAnterior[chave]
            val dataPreservada = anterior?.first?.takeIf { it.isNotBlank() } ?: hojeStr
            val custoPreservado = anterior?.second?.takeIf { it.isNotBlank() } ?: custoAtualStr
            "${item.numeroCliente}|${item.megas}|${item.valorMT}|${item.hora}|${item.simInfo}|${item.status}|$dataPreservada|$custoPreservado"
        }

        preferencias.edit()
            .putString("historico_transferencias", dados)
            .commit()
    }

    override fun onResume() {
        super.onResume()
        consumirNgsyncPendentes()
        sincronizarEstadoCompleto()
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
                    executor1Online, sim1Usados, "SIM 1 / SIM 2"
                ),
                AgenteExecutor(
                    2, "Agente Local 2", "A2",
                    executor2Online, sim2Usados, "SIM 1 / SIM 2"
                )
            )
        )
    }

    private fun sincronizarExecutoresComEstado() {
        val simAtual = obterSimVisivelNaUi()
        val rotuloSim = "SIM 1 · SIM 2 (Ativo: SIM $simAtual)"

        if (executores.size >= 1) {
            executores[0].vendas = sim1Usados + sim2Usados
            executores[0].simTag = rotuloSim
            executores[0].online = preferencias.getBoolean("executor_1_online", executorLocalAtivo)
        }

        if (executores.size >= 2) {
            executores[1].vendas = sim2Usados
            executores[1].simTag = rotuloSim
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
        val chaveSync = "$acao:$id"

        if (jaProcessouSyncId(chaveSync)) return
        marcarSyncIdVisto(chaveSync)
        registarEventoSync(enviado = false)

        when (acao) {
            "SEND" -> {
                if (partes.size < 6) return
                val numero = normalizarNumeroMocambique(partes[3])
                val megas = partes[4].toIntOrNull() ?: 0
                val sim = partes[5].toIntOrNull()?.coerceIn(1, 2) ?: resolverSimAutomaticoComFallback(notificarServico = false)

                if (numero.length >= 9 && megas > 0) {
                    sincronizarEstadoCompleto()

                    val ultimoProcessado = preferencias.getString("ultimo_pedido_processado_id", "") ?: ""
                    val jaExiste = pedidoEmCurso?.id == id ||
                        filaEspera.any { it.id == id } ||
                        ultimoProcessado == id

                    if (!jaExiste) {
                        val hora = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                        val pedido = PedidoFila(
                            id = id,
                            numeroCliente = numero,
                            megas = megas,
                            hora = hora,
                            origemRemota = normalizarNumeroMocambique(remetenteSms).ifBlank { null }
                        )

                        simSelecionado = sim
                        guardarContadores()

                        filaEspera.add(pedido)
                        guardarFila()
                        if (!filaPausada && executorLocalAtivo) {
                            processarProximaFilaSePossivel()
                        }
                    }

                    if (::content.isInitialized && (abaAtual == "Fila" || abaAtual == "Início")) {
                        navegarPara(abaAtual)
                    }
                }
            }

            "STATUS" -> {
                if (partes.size < 6) return
                val numero = normalizarNumeroMocambique(partes[3])
                val megas = partes[4].toIntOrNull() ?: 0
                val estado = partes[5].uppercase(Locale.ROOT)
                val hora = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                val origemLimpa = normalizarNumeroMocambique(remetenteSms).ifBlank { "REMOTO" }

                val statusFormatado = when (estado) {
                    "CONCLUIDO", "ENTREGUE", "OK" -> "Entregue"
                    "INCERTO" -> "Incerto"
                    else -> "Falhou"
                }

                concluidos.add(
                    0,
                    TransacaoConcluida(
                        numeroCliente = numero,
                        megas = megas,
                        valorMT = calcularValorEstimadoMT(megas),
                        hora = hora,
                        simInfo = "Sync $origemLimpa",
                        status = statusFormatado
                    )
                )
                guardarHistoricoTransferencias()

                if (::content.isInitialized && (abaAtual == "Concluídos" || abaAtual == "Início")) {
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

        resolverSimAutomaticoComFallback(notificarServico = true)
        carregarFila()
        filaEspera.add(novoPedido)
        guardarFila()

        Toast.makeText(
            this,
            "Pedido adicionado à fila: $limpo (${megas} MB).",
            Toast.LENGTH_SHORT
        ).show()

        if (!filaPausada && executorLocalAtivo) {
            processarProximaFilaSePossivel()
        }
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

            val pedidosCircle = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = oval(Color.rgb(8, 48, 39), green)

                addView(
                    txt("$totalConcluidas", 25f, white, true).apply {
                        gravity = Gravity.CENTER
                    }
                )
                addView(txt("PEDIDOS", 10f, green, true).apply {
                    gravity = Gravity.CENTER
                })
                addView(txt("ATENDIDOS", 10f, green, true).apply {
                    gravity = Gravity.CENTER
                })
            }

            addView(
                pedidosCircle,
                LinearLayout.LayoutParams(dp(124), dp(124)).apply {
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
            Triple("➤", "Enviar megas", { navegarPara("Fila") }),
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
                            definirSimManualNaUi(numero)
                            navegarPara("Início")
                        },
                        LinearLayout.LayoutParams(0, dp(30), 1f).apply {
                            rightMargin = dp(4)
                        }
                    )
                }

                btns.addView(
                    smallActionBtn("Reset", yellow) {
                        if (numero == 1) {
                            sim1Usados = 0
                            preferencias.edit().putBoolean("modo_sim_manual", false).commit()
                        } else {
                            sim2Usados = 0
                        }
                        guardarContadores()
                        resolverSimAutomaticoComFallback(notificarServico = true)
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
                    val novoEstadoPausa = !filaPausada
                    filaPausada = novoEstadoPausa
                    preferencias.edit().putBoolean("fila_pausada", novoEstadoPausa).commit()

                    if (!novoEstadoPausa && executorLocalAtivo) {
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
    // PÁGINA META E PAINEL DE LUCRO — NGUIRAZE NET
    // ============================================================

    private fun telaMeta() {
        var semanaSelecionada = 1
        var simFiltro: Int? = null

        val brutoHistorico = preferencias.getString("historico_transferencias", "") ?: ""
        val sdfData = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()

        data class RegistoPainel(
            val chaveUnica: String,
            val megas: Int,
            val valorRecebidoMt: Double,
            val custoPorGbNoPedido: Double,
            val status: String,
            val simSlot: Int?,
            val semana: Int?,
            val diaIdx: Int?
        )

        val mapaMetaPorChave = mutableMapOf<String, Triple<Int?, Int?, Double?>>()
        val itensHistorico = mutableListOf<RegistoPainel>()

        if (brutoHistorico.isNotBlank()) {
            brutoHistorico.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEachIndexed { idx, linha ->
                val p = linha.split("|")
                if (p.size >= 6) {
                    val numero = p[0].trim()
                    val megas = p[1].trim().toIntOrNull() ?: 0
                    val valorMt = p[2].trim().replace(",", ".").toDoubleOrNull() ?: 0.0
                    val hora = p[3].trim()
                    val simTxt = p[4].trim()
                    val status = p[5].trim()

                    val slot = when {
                        simTxt.contains("1") -> 1
                        simTxt.contains("2") -> 2
                        else -> null
                    }

                    var sem: Int? = null
                    var dia: Int? = null
                    if (p.size >= 7 && p[6].trim().isNotEmpty()) {
                        val dataParsed = try { sdfData.parse(p[6].trim()) } catch (_: Exception) { null }
                        if (dataParsed != null) {
                            cal.time = dataParsed
                            sem = (((cal.get(Calendar.DAY_OF_MONTH) - 1) / 7) + 1).coerceIn(1, 4)
                            dia = when (cal.get(Calendar.DAY_OF_WEEK)) {
                                Calendar.MONDAY -> 0
                                Calendar.TUESDAY -> 1
                                Calendar.WEDNESDAY -> 2
                                Calendar.THURSDAY -> 3
                                Calendar.FRIDAY -> 4
                                Calendar.SATURDAY -> 5
                                Calendar.SUNDAY -> 6
                                else -> null
                            }
                        }
                    }

                    val custoPedidoGb = if (p.size >= 8 && p[7].trim().isNotEmpty()) {
                        p[7].trim().replace(",", ".").toDoubleOrNull() ?: custoPorGb
                    } else {
                        custoPorGb
                    }

                    val chave = if (hora.isNotBlank()) {
                        "$numero|$megas|$hora|$status"
                    } else {
                        "h_$idx|$numero|$megas|$status"
                    }

                    if (hora.isNotBlank()) {
                        mapaMetaPorChave[chave] = Triple(sem, dia, custoPedidoGb)
                    }

                    itensHistorico.add(
                        RegistoPainel(
                            chaveUnica = chave,
                            megas = megas,
                            valorRecebidoMt = valorMt,
                            custoPorGbNoPedido = custoPedidoGb,
                            status = status,
                            simSlot = slot,
                            semana = sem,
                            diaIdx = dia
                        )
                    )
                }
            }
        }

        val origemDados: List<RegistoPainel> = if (concluidos.isNotEmpty()) {
            val vistos = mutableSetOf<String>()
            concluidos.mapNotNull { item ->
                val chave = "${item.numeroCliente}|${item.megas}|${item.hora}|${item.status}"
                if (!vistos.add(chave)) return@mapNotNull null

                val metaInfo = mapaMetaPorChave[chave]
                val slot = when {
                    item.simInfo.contains("1") -> 1
                    item.simInfo.contains("2") -> 2
                    else -> null
                }

                RegistoPainel(
                    chaveUnica = chave,
                    megas = item.megas,
                    valorRecebidoMt = item.valorMT.toDouble(),
                    custoPorGbNoPedido = metaInfo?.third ?: custoPorGb,
                    status = item.status,
                    simSlot = slot,
                    semana = metaInfo?.first,
                    diaIdx = metaInfo?.second
                )
            }
        } else {
            val vistos = mutableSetOf<String>()
            itensHistorico.filter { vistos.add(it.chaveUnica) }
        }

        val contentorDinamico = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val cabecalho = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                txt("‹", 26f, white, true).apply {
                    setPadding(0, 0, dp(10), 0)
                    setOnClickListener { navegarPara("Início") }
                }
            )
            val titCol = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(txt("Painel de Lucro & Meta", 19f, cyan, true))
                addView(txt("Executor Local · Dados reais", 11f, lightBlue))
            }
            addView(titCol, LinearLayout.LayoutParams(0, -2, 1f))
        }
        content.addView(cabecalho)

        val lblCusto = txt(
            String.format(Locale("pt", "MZ"), "Custo configurado: %.1f MT/GB (toque p/ alterar)", custoPorGb),
            12f,
            cyan,
            true
        ).apply {
            setPadding(0, dp(6), 0, dp(10))
            setOnClickListener {
                abrirDialogoEditarTexto(
                    tituloDialogo = "Custo por GB (MT)",
                    dica = "Padrão: 15",
                    valorAtual = custoPorGb.toString(),
                    tipoEntrada = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                ) { novoTexto ->
                    val valor = novoTexto.replace(",", ".").toDoubleOrNull()
                    if (valor != null && valor >= 0.0) {
                        custoPorGb = valor
                        navegarPara("Meta")
                    }
                }
            }
        }
        content.addView(lblCusto)
        content.addView(contentorDinamico)

        fun mbParaGb(mb: Int): Double = mb.toDouble() / 1024.0
        fun custoPedido(item: RegistoPainel): Double = mbParaGb(item.megas) * item.custoPorGbNoPedido
        fun lucroPedido(item: RegistoPainel): Double = item.valorRecebidoMt - custoPedido(item)

        fun redesenhar() {
            contentorDinamico.removeAllViews()

            val filtrados = if (simFiltro == null) {
                origemDados
            } else {
                origemDados.filter { it.simSlot == simFiltro }
            }

            val entregues = filtrados.filter { it.status.equals("Entregue", true) }
            val incertos = filtrados.filter { it.status.equals("Incerto", true) }
            val falhados = filtrados.filter { it.status.equals("Falhou", true) }

            val mbEntregues = entregues.sumOf { it.megas }
            val gbVendidos = mbParaGb(mbEntregues)
            val gbIncerto = mbParaGb(incertos.sumOf { it.megas })
            val gbFalhou = mbParaGb(falhados.sumOf { it.megas })

            val custoVendido = entregues.sumOf { custoPedido(it) }
            val lucro = entregues.sumOf { lucroPedido(it) }

            val progressoMeta = if (metaGb > 0) {
                (gbVendidos / metaGb.toDouble()).toFloat().coerceIn(0f, 1f)
            } else {
                0f
            }

            val metaCard = cardBox(cardNavy, borderBlue)
            metaCard.addView(txt("META DE VENDAS", 11f, lightBlue, true))
            metaCard.addView(
                txt(
                    String.format(Locale("pt", "MZ"), "%.2f / %d GB (%d%%)", gbVendidos, metaGb, (progressoMeta * 100).toInt()),
                    18f,
                    white,
                    true
                )
            )
            metaCard.addView(
                ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progress = (progressoMeta * 100).toInt()
                    progressTintList = ColorStateList.valueOf(green)
                    progressBackgroundTintList = ColorStateList.valueOf(borderBlue)
                },
                LinearLayout.LayoutParams(-1, dp(10)).apply { topMargin = dp(8); bottomMargin = dp(8) }
            )
            metaCard.addView(
                smallActionBtn("Alterar meta", cyan) {
                    abrirDialogoEditarTexto(
                        tituloDialogo = "Definir meta em GB",
                        dica = "Ex: 10",
                        valorAtual = metaGb.toString(),
                        tipoEntrada = InputType.TYPE_CLASS_NUMBER
                    ) { texto ->
                        val novaMeta = texto.toIntOrNull()
                        if (novaMeta != null && novaMeta > 0) {
                            metaGb = novaMeta
                            redesenhar()
                        }
                    }
                },
                LinearLayout.LayoutParams(dp(120), dp(32))
            )
            contentorDinamico.addView(metaCard)

            fun kpiCard(titulo: String, valor: String, sub: String, cor: Int): LinearLayout {
                return cardBox(cardDark, borderBlue).apply {
                    addView(txt(titulo, 10f, lightBlue, true))
                    addView(txt(valor, 16f, cor, true).apply { setPadding(0, dp(4), 0, dp(2)) })
                    addView(txt(sub, 10f, lightBlue))
                }
            }

            val kpiRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            kpiRow1.addView(
                kpiCard("GB VENDIDOS", String.format(Locale("pt", "MZ"), "%.2f GB", gbVendidos), "${entregues.size} entregas", green),
                LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) }
            )
            kpiRow1.addView(
                kpiCard("INCERTO", String.format(Locale("pt", "MZ"), "%.2f GB", gbIncerto), "${incertos.size} pendentes", yellow),
                LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(4) }
            )
            contentorDinamico.addView(kpiRow1)

            val kpiRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            kpiRow2.addView(
                kpiCard("LUCRO", String.format(Locale("pt", "MZ"), "%.1f MT", lucro), String.format(Locale("pt", "MZ"), "Custo: %.1f MT", custoVendido), cyan),
                LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) }
            )
            kpiRow2.addView(
                kpiCard("GB FALHOU", String.format(Locale("pt", "MZ"), "%.2f GB", gbFalhou), "${falhados.size} falhas", red),
                LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(4) }
            )
            contentorDinamico.addView(kpiRow2)

            val semanaCard = cardBox(cardDark, borderBlue)
            val entregasSemana = entregues.filter {
                it.semana == semanaSelecionada && it.diaIdx != null
            }
            val diasLabels = listOf("Seg", "Ter", "Qua", "Qui", "Sex", "Sáb", "Dom")
            val totaisDia = (0..6).map { d ->
                mbParaGb(entregasSemana.filter { it.diaIdx == d }.sumOf { it.megas })
            }
            val somaSemana = totaisDia.sum()
            val maxDia = (totaisDia.maxOrNull() ?: 0.0).coerceAtLeast(0.1)

            val topoSemana = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(txt("GB DISTRIBUÍDOS POR SEMANA", 12f, white, true), LinearLayout.LayoutParams(0, -2, 1f))
                addView(txt(String.format(Locale("pt", "MZ"), "%.2f GB", somaSemana), 11f, cyan, true))
            }
            semanaCard.addView(topoSemana)

            val pillsSem = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, dp(10))
            }
            for (s in 1..4) {
                val sel = s == semanaSelecionada
                pillsSem.addView(
                    txt("Sem $s", 11f, if (sel) cyan else lightBlue, true).apply {
                        gravity = Gravity.CENTER
                        setPadding(dp(6), dp(6), dp(6), dp(6))
                        background = roundRect(
                            if (sel) Color.rgb(12, 46, 98) else bgTop,
                            if (sel) cyan else borderBlue,
                            8
                        )
                        setOnClickListener {
                            semanaSelecionada = s
                            redesenhar()
                        }
                    },
                    LinearLayout.LayoutParams(0, -2, 1f).apply {
                        if (s > 1) leftMargin = dp(4)
                    }
                )
            }
            semanaCard.addView(pillsSem)

            val barrasRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.BOTTOM
            }
            for (i in 0..6) {
                val valDia = totaisDia[i]
                val alturaBarra = if (valDia > 0.0) ((valDia / maxDia) * dp(56)).toInt().coerceAtLeast(dp(10)) else dp(6)
                val colDia = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    addView(txt(String.format(Locale.US, "%.1f", valDia), 10f, lightBlue).apply { setPadding(0, 0, 0, dp(3)) })
                    addView(
                        View(this@MainActivity).apply {
                            background = roundRect(if (valDia > 0.0) green else borderBlue, Color.TRANSPARENT, 5)
                        },
                        LinearLayout.LayoutParams(dp(18), alturaBarra)
                    )
                    addView(txt(diasLabels[i], 10f, white, true).apply { setPadding(0, dp(4), 0, 0) })
                }
                barrasRow.addView(colDia, LinearLayout.LayoutParams(0, -2, 1f))
            }
            semanaCard.addView(barrasRow)
            contentorDinamico.addView(semanaCard)

            val todosEntregues = origemDados.filter { it.status.equals("Entregue", true) }
            val totalExecutorLocal = mbParaGb(todosEntregues.sumOf { it.megas })
            val gbSim1 = mbParaGb(todosEntregues.filter { it.simSlot == 1 }.sumOf { it.megas })
            val gbSim2 = mbParaGb(todosEntregues.filter { it.simSlot == 2 }.sumOf { it.megas })

            val execCard = cardBox(cardDark, borderBlue)
            execCard.addView(txt("EXECUTOR LOCAL", 12f, cyan, true))
            execCard.addView(
                txt(
                    String.format(Locale("pt", "MZ"), "Total Executor Local: %.2f GB", totalExecutorLocal),
                    16f,
                    white,
                    true
                ).apply {
                    setPadding(0, dp(4), 0, dp(8))
                    setOnClickListener {
                        simFiltro = null
                        redesenhar()
                    }
                }
            )

            val simRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun simBox(rotulo: String, valorGb: Double, slot: Int): LinearLayout {
                val ativo = simFiltro == slot
                return cardBox(
                    if (ativo) Color.rgb(10, 38, 36) else cardNavy,
                    if (ativo) cyan else borderBlue
                ).apply {
                    addView(txt(rotulo, 11f, if (ativo) cyan else lightBlue, true))
                    addView(txt(String.format(Locale("pt", "MZ"), "%.2f GB", valorGb), 15f, green, true).apply { setPadding(0, dp(4), 0, 0) })
                    setOnClickListener {
                        simFiltro = if (simFiltro == slot) null else slot
                        redesenhar()
                    }
                }
            }
            simRow.addView(simBox("SIM 1", gbSim1, 1), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) })
            simRow.addView(simBox("SIM 2", gbSim2, 2), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(4) })
            execCard.addView(simRow)
            contentorDinamico.addView(execCard)
        }

        redesenhar()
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
                    setPadding(dp(9), dp(9), dp(9), dp(9))
                    background = roundRect(
                        cardDark,
                        if (onlineAgente) Color.rgb(48, 150, 105) else borderBlue,
                        14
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

                val colTit = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(7), 0, 0, 0)

                    addView(txt(agente.nome, 12f, white, true).apply {
                        maxLines = 1
                    })

                    addView(txt("#${agente.id} · S1:$sim1Usados S2:$sim2Usados", 10f, lightBlue))
                }

                topo.addView(
                    badgeSigla,
                    LinearLayout.LayoutParams(dp(36), dp(36))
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
                    setPadding(dp(7), dp(3), dp(7), dp(3))
                }

                cardAgente.addView(
                    pillEstado,
                    LinearLayout.LayoutParams(-2, -2).apply {
                        topMargin = dp(8)
                    }
                )

                val separador = View(this).apply {
                    setBackgroundColor(borderBlue)
                }

                cardAgente.addView(
                    separador,
                    LinearLayout.LayoutParams(-1, dp(1)).apply {
                        topMargin = dp(8)
                        bottomMargin = dp(6)
                    }
                )

                cardAgente.addView(
                    txt("${agente.vendas}", 19f, corEstado, true)
                )

                val rodapeVendas = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                rodapeVendas.addView(
                    txt("vendas · 2 SIMs", 11f, lightBlue),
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
                        .commit()

                    if (agente.id == 1 && agente.online && !filaPausada) {
                        processarProximaFilaSePossivel()
                    }

                    navegarPara("Fila")
                }

                linhaCartoes.addView(
                    cardAgente,
                    LinearLayout.LayoutParams(dp(146), -2).apply {
                        if (idx > 0) leftMargin = dp(8)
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
            txt("▶  ENVIO MANUAL", 11f, lightBlue, true).apply {
                setPadding(0, dp(12), 0, dp(8))
            }
        )

        val numeroCampo = EditText(this).apply {
            hint = "📞  Número do cliente"
            setHintTextColor(lightBlue)
            setTextColor(white)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_PHONE
            isSingleLine = true
            setPadding(dp(16), 0, dp(12), 0)
            background = roundRect(Color.BLACK, borderBlue, 18)
        }

        val megasCampo = EditText(this).apply {
            hint = "⌁🛜  Megabytes"
            setHintTextColor(lightBlue)
            setTextColor(white)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            setPadding(dp(16), 0, dp(12), 0)
            background = roundRect(Color.BLACK, borderBlue, 18)
        }

        val envioCard = cardBox(cardDark, borderBlue)

        envioCard.addView(txt("➤   Envio manual", 14f, white, true))
        envioCard.addView(
            txt("Preencha os dados para registar um pedido.", 11f, lightBlue).apply {
                setPadding(0, dp(4), 0, dp(12))
            }
        )
        envioCard.addView(txt("PACOTES RÁPIDOS", 10f, lightBlue, true))

        val pacotes = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val pacote100 = TextView(this).apply {
            text = "100MB\n3 MT"
            textSize = 12f
            setTextColor(green)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundRect(Color.BLACK, green, 14)
            setPadding(dp(18), dp(8), dp(18), dp(8))

            setOnClickListener {
                megasCampo.setText("100")
            }
        }

        pacotes.addView(pacote100)
        pacotes.addView(
            txt("  ›", 22f, white).apply {
                setPadding(dp(12), 0, 0, 0)
            }
        )

        envioCard.addView(
            pacotes,
            LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(8)
                bottomMargin = dp(14)
            }
        )

        envioCard.addView(
            View(this).apply { setBackgroundColor(borderBlue) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(14) }
        )

        envioCard.addView(
            numeroCampo,
            LinearLayout.LayoutParams(-1, dp(46)).apply { bottomMargin = dp(14) }
        )

        envioCard.addView(
            megasCampo,
            LinearLayout.LayoutParams(-1, dp(46)).apply { bottomMargin = dp(6) }
        )

        envioCard.addView(
            txt("Transfira entre 100MB a 10240MB (10GB).", 10f, lightBlue).apply {
                setPadding(dp(4), dp(4), 0, dp(12))
            }
        )

        val despachar = smallActionBtn("➤  Despachar para um Agente", green) {
            val numero = numeroCampo.text.toString().trim()
            val megas = megasCampo.text.toString().trim().toIntOrNull()

            if (numero.isEmpty()) {
                Toast.makeText(this, "Introduza o número do cliente.", Toast.LENGTH_SHORT).show()
            } else if (numero.length < 9) {
                Toast.makeText(this, "Verifique o número do cliente.", Toast.LENGTH_SHORT).show()
            } else if (megas == null || megas < 100) {
                Toast.makeText(this, "O mínimo é 100 MB.", Toast.LENGTH_SHORT).show()
            } else {
                val simParaUsar = resolverSimAutomaticoComFallback(notificarServico = false)
                val numeroLimpo = normalizarNumeroMocambique(numero)
                val hora = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                val novoPedido = PedidoFila(
                    id = System.currentTimeMillis().toString(),
                    numeroCliente = numeroLimpo,
                    megas = megas,
                    hora = hora
                )

                if (prefsSmsSync.getBoolean("enviar_dados_auto", false)) {
                    enviarSmsSync("NGSYNC|SEND|${novoPedido.id}|${novoPedido.numeroCliente}|${novoPedido.megas}|$simParaUsar")
                }

                carregarFila()
                filaEspera.add(novoPedido)
                guardarFila()

                val usadosAtivo = if (simParaUsar == 1) sim1Usados else sim2Usados

                if (usadosAtivo >= limiteDiarioSim) {
                    Toast.makeText(
                        this,
                        "Limite do SIM $simParaUsar atingido ($limiteDiarioSim). Pedido na fila.",
                        Toast.LENGTH_LONG
                    ).show()
                } else if (filaPausada || !executorLocalAtivo) {
                    Toast.makeText(
                        this,
                        "Pedido guardado na fila de espera.",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        this,
                        "Pedido enviado para o executor (${novoPedido.numeroCliente}) no SIM $simParaUsar.",
                        Toast.LENGTH_SHORT
                    ).show()
                    processarProximaFilaSePossivel()
                }

                navegarPara("Fila")
            }
        }

        envioCard.addView(despachar, LinearLayout.LayoutParams(-1, dp(42)))
        content.addView(envioCard)

        content.addView(
            sectionHeaderWithTrash(
                "⌛  EM CURSO AGORA",
                if (pedidoEmCurso != null) 1 else 0
            ) {
                if (pedidoEmCurso != null) {
                    val num = pedidoEmCurso!!.numeroCliente
                    pedidoEmCurso = null
                    guardarPedidoEmCurso()
                    ussdPedidoPrefs.edit().putBoolean("ativo", false).commit()
                    Toast.makeText(this, "Ordem em curso ($num) removida.", Toast.LENGTH_SHORT).show()
                    if (!filaPausada && executorLocalAtivo) {
                        processarProximaFilaSePossivel()
                    }
                    navegarPara("Fila")
                } else {
                    Toast.makeText(this, "Nenhuma ordem em curso.", Toast.LENGTH_SHORT).show()
                }
            }
        )

        val emCurso = cardBox(cardDark, borderBlue)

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

            val btnPararCurso = smallActionBtn("⏸️ Parar", red) {
                val num = pedidoEmCurso!!.numeroCliente
                pedidoEmCurso = null
                guardarPedidoEmCurso()
                ussdPedidoPrefs.edit().putBoolean("ativo", false).commit()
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
        return cardBox(cardDark, borderBlue).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL

            val infoPedido = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(txt("${index + 1}.  ${pedido.numeroCliente}", 13f, white, true))
                addView(txt("${pedido.megas} MB · ${pedido.hora}", 11f, lightBlue))
            }

            val btnInterromperPedido = smallActionBtn("⏹", red) {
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

        val filtros = listOf("Todos", "Entregue", "Falhou", "Incerto", "Em fila")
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
                    if (filtro != "Em fila") rightMargin = dp(3)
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
            else -> emptyList()
        }

        val mostrarFila = filtroConclusao == "Todos" || filtroConclusao == "Em fila"
        val total = lista.size + if (mostrarFila) filaEspera.size else 0

        content.addView(
            txt("$total REGISTOS", 12f, cyan, true).apply {
                setPadding(0, 0, 0, dp(10))
            }
        )

        lista.forEach { content.addView(buildTransacaoRow(it)) }

        if (mostrarFila) {
            filaEspera.forEach { pedido ->
                val linha = cardBox(cardDark, borderBlue).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL

                    val info = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(txt(pedido.numeroCliente, 15f, white, true))
                        addView(txt("${pedido.megas} MB · ${pedido.hora}", 11f, lightBlue))
                    }

                    addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(pillBadge("Em fila", yellow, Color.rgb(55, 43, 12), yellow))
                }
                content.addView(linha)
            }
        }

        if (total == 0) {
            content.addView(
                cardBox(cardDark, borderBlue).apply {
                    addView(txt("Não existem registos nesta categoria.", 13f, lightBlue))
                }
            )
        }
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

        val numAtivo = obterNumeroSim(simAtivo)
        val numOutro = obterNumeroSim(outroSim)
        val saldoAtivo = obterSaldoSim(simAtivo)
        val saldoOutro = obterSaldoSim(outroSim)

        val progressoAtivo = if (limiteAtual > 0) {
            (usadosAtivo.toFloat() / limiteAtual.toFloat()).coerceIn(0f, 1f)
        } else 0f

        val ativoCard = cardBox(Color.rgb(10, 28, 22), green)

        ativoCard.addView(
            txt("Sub ID: $simAtivo", 11f, lightBlue).apply {
                setPadding(0, 0, 0, dp(6))
            }
        )

        val faixaNumero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundRect(Color.rgb(42, 12, 16), red, 12)
        }

        val colNum = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                txt(
                    if (numAtivo.isNotBlank()) numAtivo else "Definir número do SIM $simAtivo",
                    15f,
                    white,
                    true
                )
            )
            addView(
                pillBadge(
                    if (simAtivo == 1) "VODACOM" else "MOVITEL",
                    red,
                    Color.rgb(75, 18, 24),
                    red
                ).apply {
                    setPadding(dp(6), dp(2), dp(6), dp(2))
                }
            )
        }

        faixaNumero.addView(
            txt("📞", 16f, red, true).apply { setPadding(0, 0, dp(10), 0) }
        )
        faixaNumero.addView(colNum, LinearLayout.LayoutParams(0, -2, 1f))
        faixaNumero.addView(
            txt("⌕ Actualizar", 12f, lightBlue, true).apply {
                setPadding(dp(6), dp(4), dp(4), dp(4))
                setOnClickListener {
                    abrirDialogoEditarTexto(
                        "Número do SIM $simAtivo",
                        "Ex: 84xxxxxxx ou 25884xxxxxxx",
                        numAtivo,
                        InputType.TYPE_CLASS_PHONE
                    ) { novoNum ->
                        guardarNumeroSim(simAtivo, novoNum)
                        navegarPara("SIMs")
                    }
                }
            }
        )
        ativoCard.addView(faixaNumero)

        val linhaEstado = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(10))
        }

        val circuloSim = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = oval(Color.rgb(9, 36, 28), green)
            addView(txt("$usadosAtivo", 22f, white, true))
            addView(txt("de $limiteAtual", 11f, lightBlue))
        }

        val colDireita = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            addView(txt("Transferências hoje", 12f, lightBlue))
            addView(
                txt(
                    "$restantesAtivo restantes",
                    16f,
                    if (restantesAtivo > 0) green else yellow,
                    true
                ).apply {
                    setPadding(0, dp(2), 0, dp(4))
                }
            )
            addView(
                txt(
                    if (usadosAtivo < limiteAtual) "✓ A funcionar normalmente" else "⚠ Limite diário atingido",
                    12f,
                    if (usadosAtivo < limiteAtual) green else yellow,
                    true
                )
            )
        }

        linhaEstado.addView(circuloSim, LinearLayout.LayoutParams(dp(84), dp(84)))
        linhaEstado.addView(colDireita, LinearLayout.LayoutParams(0, -2, 1f))
        ativoCard.addView(linhaEstado)

        val barraSyncSim = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundRect(cardDark, borderBlue, 10)
        }

        val infoSyncSim = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                txt(
                    if (saldoAtivo.isNotBlank()) "Saldo: $saldoAtivo" else "nunca sincronizado",
                    12f,
                    lightBlue
                )
            )
        }

        barraSyncSim.addView(
            txt("(•)", 13f, green, true).apply { setPadding(0, 0, dp(8), 0) }
        )
        barraSyncSim.addView(infoSyncSim, LinearLayout.LayoutParams(0, -2, 1f))
        barraSyncSim.addView(
            txt("✎", 15f, lightBlue, true).apply {
                setPadding(dp(8), dp(4), dp(8), dp(4))
                setOnClickListener {
                    abrirDialogoEditarTexto(
                        "Saldo / Nota do SIM $simAtivo",
                        "Ex: 500 MB ou 25 MT",
                        saldoAtivo,
                        InputType.TYPE_CLASS_TEXT
                    ) { novoSaldo ->
                        guardarSaldoSim(simAtivo, novoSaldo)
                        navegarPara("SIMs")
                    }
                }
            }
        )
        barraSyncSim.addView(
            txt("↻", 16f, green, true).apply {
                setPadding(dp(6), dp(4), dp(2), dp(4))
                setOnClickListener {
                    if (progressoAtivo >= 0f) navegarPara("SIMs")
                }
            }
        )
        ativoCard.addView(barraSyncSim)
        content.addView(ativoCard)

        content.addView(
            txt("OUTROS CARTÕES", 12f, lightBlue, true).apply {
                setPadding(0, dp(8), 0, dp(8))
            }
        )

        val outroCard = cardBox(cardDark, borderBlue)
        val topoOutro = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topoOutro.addView(
            txt("SIM $outroSim", 16f, white, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        topoOutro.addView(
            smallActionBtn("Usar", green) {
                definirSimManualNaUi(outroSim)
                navegarPara("SIMs")
            },
            LinearLayout.LayoutParams(dp(72), dp(32))
        )
        outroCard.addView(topoOutro)

        val progOutro = ProgressBar(
            this,
            null,
            android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = limiteAtual
            progress = outrosUsados.coerceIn(0, limiteAtual)
            progressTintList = ColorStateList.valueOf(green)
            progressBackgroundTintList = ColorStateList.valueOf(borderBlue)
        }
        outroCard.addView(
            progOutro,
            LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(8) }
        )
        outroCard.addView(
            txt("$outrosUsados/$limiteAtual", 11f, lightBlue).apply {
                gravity = Gravity.END
                setPadding(0, dp(2), 0, dp(8))
            }
        )

        val faixaOutroNum = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundRect(Color.rgb(12, 38, 28), green, 12)
        }

        val operadoraOutro = if (outroSim == 1) "VODACOM" else "MOVITEL"
        val rotuloOutro = if (numOutro.isNotBlank()) "$numOutro · $operadoraOutro" else operadoraOutro

        faixaOutroNum.addView(
            txt("📞", 15f, green).apply { setPadding(0, 0, dp(10), 0) }
        )
        faixaOutroNum.addView(
            txt(rotuloOutro, 13f, white, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        faixaOutroNum.addView(
            txt("⌕ Consultar número", 12f, green, true).apply {
                setOnClickListener {
                    abrirDialogoEditarTexto(
                        "Número do SIM $outroSim",
                        "Ex: 86xxxxxxx ou 25886xxxxxxx",
                        numOutro,
                        InputType.TYPE_CLASS_PHONE
                    ) { novoNum ->
                        guardarNumeroSim(outroSim, novoNum)
                        navegarPara("SIMs")
                    }
                }
            }
        )
        outroCard.addView(faixaOutroNum)

        val linhaSaldoOutro = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        linhaSaldoOutro.addView(
            txt(
                if (saldoOutro.isNotBlank()) "Saldo: $saldoOutro" else "Saldo:",
                13f,
                lightBlue
            ),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        linhaSaldoOutro.addView(
            txt("✎", 15f, lightBlue).apply {
                setPadding(dp(8), dp(2), dp(8), dp(2))
                setOnClickListener {
                    abrirDialogoEditarTexto(
                        "Saldo do SIM $outroSim",
                        "Ex: 200 MB ou 15 MT",
                        saldoOutro,
                        InputType.TYPE_CLASS_TEXT
                    ) { novoSaldo ->
                        guardarSaldoSim(outroSim, novoSaldo)
                        navegarPara("SIMs")
                    }
                }
            }
        )
        linhaSaldoOutro.addView(
            txt("↻", 16f, green).apply {
                setPadding(dp(6), dp(2), dp(2), dp(2))
                setOnClickListener { navegarPara("SIMs") }
            }
        )
        outroCard.addView(linhaSaldoOutro)
        content.addView(outroCard)

        val sobraAtiva = preferencias.getBoolean("sobra_auto_ativa", false)
        val sobraNumero = preferencias.getString("sobra_auto_numero", "") ?: ""

        val sobraCard = cardBox(cardDark, borderBlue)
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
                    lightBlue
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
            setHintTextColor(lightBlue)
            textSize = 13f
            inputType = InputType.TYPE_CLASS_PHONE
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundRect(bgTop, borderBlue, 10)
        }
        sobraCard.addView(
            campoSobraNum,
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        )
        sobraCard.addView(
            smallActionBtn("Guardar número da sobra", cyan) {
                preferencias.edit()
                    .putString("sobra_auto_numero", campoSobraNum.text.toString().trim())
                    .apply()
                Toast.makeText(this, "Número da sobra guardado.", Toast.LENGTH_SHORT).show()
            },
            LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(8) }
        )
        content.addView(sobraCard)

        val limiteCard = cardBox(cardDark, borderBlue)
        limiteCard.addView(txt("Limite diário por SIM", 14f, white, true))
        limiteCard.addView(
            txt(
                "10 por omissão (o normal em Moçambique) muda só se souberes que o teu é diferente.",
                11f,
                lightBlue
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
            background = roundRect(bgTop, borderBlue, 10)
        }

        linhaLimite.addView(campoLimite, LinearLayout.LayoutParams(dp(64), -2))
        linhaLimite.addView(
            txt("transferências/dia", 12f, lightBlue).apply {
                setPadding(dp(10), 0, dp(10), 0)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        linhaLimite.addView(
            smallActionBtn("Guardar", green) {
                val novoLimite = campoLimite.text.toString().trim().toIntOrNull()
                if (novoLimite == null || novoLimite !in 1..100) {
                    Toast.makeText(this, "Introduz um limite entre 1 e 100.", Toast.LENGTH_SHORT).show()
                } else {
                    limiteDiarioSim = novoLimite
                    Toast.makeText(this, "Limite diário atualizado para $novoLimite.", Toast.LENGTH_SHORT).show()
                    navegarPara("SIMs")
                }
            },
            LinearLayout.LayoutParams(dp(92), dp(38))
        )
        limiteCard.addView(linhaLimite)
        content.addView(limiteCard)

        val diagCard = cardBox(cardDark, borderBlue)
        var diagExpandido = false

        val cabDiag = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        cabDiag.addView(
            txt("⌕  Diagnóstico avançado", 14f, white, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        val setaDiag = txt("⌄", 18f, lightBlue, true)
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
        corpoDiag.addView(txt(ultimaLeitura, 11f, lightBlue))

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

    private fun telaConfig() {
        content.addView(txt("Configurações", 20f, white, true))

        content.addView(
            txt(
                "Personaliza e controla o funcionamento do aplicativo.",
                12f,
                lightBlue
            ).apply { setPadding(0, 0, 0, dp(12)) }
        )

        fun adicionarSecao(
            nome: String,
            estadoTexto: String,
            conteudo: LinearLayout,
            corEstado: Int = yellow
        ) {
            val cartao = cardBox(cardDark, borderBlue)
            var expandida = true

            val titulo = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            titulo.addView(txt("☷", 23f, green, true))

            val tituloTexto = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }

            tituloTexto.addView(txt(nome, 16f, white, true))
            tituloTexto.addView(txt(estadoTexto, 13f, corEstado))

            titulo.addView(tituloTexto, LinearLayout.LayoutParams(0, -2, 1f))

            val seta = txt("⌃", 22f, lightBlue, true)
            titulo.addView(seta)

            cartao.addView(titulo)

            val area = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(15), 0, 0)
            }

            area.addView(conteudo)
            cartao.addView(area)

            titulo.setOnClickListener {
                expandida = !expandida
                area.visibility = if (expandida) View.VISIBLE else View.GONE
                seta.text = if (expandida) "⌃" else "⌄"
            }

            val parametros = LinearLayout.LayoutParams(-1, -2)
            parametros.bottomMargin = dp(10)
            content.addView(cartao, parametros)
        }

        val conteudoUssd = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(txt("Serviço de Acessibilidade USSD", 15f, white, true))
            addView(
                txt(
                    "Toque aqui para abrir as definições de acessibilidade do aparelho.",
                    12f,
                    lightBlue
                )
            )
            setOnClickListener { abrirDefinicoesAcessibilidade() }
        }
        adicionarSecao("Motor USSD e Acessibilidade", "● Ajustes do executor", conteudoUssd)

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
        adicionarSecao("Confirmação de transferências", "● Verificação de sucesso", conteudoConfirmacao)

        val conteudoMeta = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(txt("Meta diária atual", 15f, white, true))
            addView(txt("$metaGb GB", 17f, cyan, true))
        }
        adicionarSecao("Meta diária", "● Meta atual: $metaGb GB", conteudoMeta)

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
    }

    // ============================================================
    // TABELA DE PREÇOS
    // ============================================================

    private fun telaTabela() {
        val prefs = preferencias
        val pacotes = mutableListOf<Pair<Int, Int>>()
        val dadosGuardados = prefs.getString("tabela_pacotes", "") ?: ""

        if (dadosGuardados.isNotBlank()) {
            dadosGuardados.split(";").forEach { item ->
                val partes = item.split(":")
                if (partes.size == 2) {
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
        var expandida = true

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

        val seta = txt("⌃", 22f, lightBlue, true)
        titulo.addView(seta)
        cartao.addView(titulo)

        val area = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(15), 0, 0)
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
            expandida = !expandida
            area.visibility = if (expandida) View.VISIBLE else View.GONE
            seta.text = if (expandida) "⌃" else "⌄"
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

        val titCol = LinearLayout(this@MainActivity).apply {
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
                    listaItens.addView(vazioBox)
                } else {
                    filtrados.forEach { reg ->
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
            "Fila" to "☰",
            "Concluídos" to "✓",
            "SIMs" to "▤",
            "Config" to "⚙"
        )

        abas.forEach { (nome, icone) ->
            val selecionada = nome == abaAtual

            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(4), dp(2), dp(4))

                if (selecionada) {
                    background = roundRect(Color.rgb(12, 46, 98), cyan, 12)
                }

                addView(
                    txt(icone, 16f, if (selecionada) cyan else lightBlue, true).apply {
                        gravity = Gravity.CENTER
                    }
                )

                addView(
                    txt(nome, 10f, if (selecionada) cyan else lightBlue, selecionada).apply {
                        gravity = Gravity.CENTER
                    }
                )

                setOnClickListener { navegarPara(nome) }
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
                addView(txt("Megas · ${item.hora} · ${item.simInfo}", 11f, lightBlue))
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
            .commit()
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
            strokeWidth = dp(2).toFloat()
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
