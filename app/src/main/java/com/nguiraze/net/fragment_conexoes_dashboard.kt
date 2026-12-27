package com.nguiraze.net

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class AgenteOnlineRemoto(
    val id: String,
    val sim1Usados: Int,
    val sim2Usados: Int,
    val filaTamanho: Int,
    val emExecucao: Boolean,
    val lastSeen: Long
)

data class PedidoFilaRemoto(
    val id: String,
    val numero: String,
    val megas: Int,
    val nomeCliente: String,
    val agenteId: String,
    val sim: Int,
    val status: String,
    val recebidoEm: Long
)

class ConexoesDashboardFragment : Fragment() {

    private val prefsDados by lazy {
        requireContext().getSharedPreferences("nguiraze_net_dados", Context.MODE_PRIVATE)
    }
    private val prefsSync by lazy {
        requireContext().getSharedPreferences("nguiraze_sms_sync", Context.MODE_PRIVATE)
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val listaAgentes = mutableListOf<AgenteOnlineRemoto>()
    private var pedidoAtual: PedidoFilaRemoto? = null
    private var totalPendentes = 0
    private var indiceTroca = 0

    private lateinit var viewHost: LinearLayout
    private lateinit var viewBot: LinearLayout
    private lateinit var viewSms: LinearLayout

    private lateinit var btnModoHost: Button
    private lateinit var btnModoBot: Button
    private lateinit var btnModoSms: Button
    private lateinit var switchNet: SwitchCompat

    private lateinit var tvSubtituloConexao: TextView
    private lateinit var tvStatusConexao: TextView
    private lateinit var tvBadgeAgenteSim: TextView
    private lateinit var tvPedidoResumo: TextView
    private lateinit var tvCronometroPedido: TextView
    private lateinit var progressPedido: ProgressBar
    private lateinit var btnTrocarAgente: Button
    private lateinit var btnVerFila: TextView
    private lateinit var tvTituloAgentes: TextView
    private lateinit var containerAgentes: LinearLayout

    private lateinit var etAgenteId: EditText
    private lateinit var btnDefinirAgente: Button

    private lateinit var tvResumoSms: TextView
    private lateinit var etNumeroSms: EditText
    private lateinit var btnGuardarSms: Button
    private lateinit var switchEnviarSmsAuto: SwitchCompat
    private lateinit var switchReceberSmsAuto: SwitchCompat
    private lateinit var btnSincronizarAgora: Button

    private val tickRunnable = object : Runnable {
        override fun run() {
            atualizarCronometro()
            mainHandler.postDelayed(this, 1000)
        }
    }

    private fun dp(v: Int): Int =
        (v * resources.displayMetrics.density).toInt()

    private fun cardBg(corHex: String, raioDp: Int = 12, bordaHex: String? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(corHex))
            cornerRadius = dp(raioDp).toFloat()
            if (bordaHex != null) setStroke(dp(1), Color.parseColor(bordaHex))
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val ctx = requireContext()

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#070B14"))
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        // ================= CABEÇALHO =================
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val headerText = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerText.addView(TextView(ctx).apply {
            text = "Painel de Conexões"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
        })
        tvSubtituloConexao = TextView(ctx).apply {
            text = "HOST • Central"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11f
        }
        headerText.addView(tvSubtituloConexao)
        header.addView(headerText)

        tvStatusConexao = TextView(ctx).apply {
            text = "● Conectado"
            setTextColor(Color.parseColor("#10B981"))
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            background = cardBg("#0F2E26", 10)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        header.addView(tvStatusConexao)
        root.addView(header)

        // ================= SELETOR HOST | BOT | SMS + NET =================
        val barraModos = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }

        val grupoBotoes = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = cardBg("#0F172A", 10)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
        }

        fun criarBtnModo(label: String): Button = Button(ctx).apply {
            text = label
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            isAllCaps = false
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }

        btnModoHost = criarBtnModo("HOST")
        btnModoBot = criarBtnModo("BOT")
        btnModoSms = criarBtnModo("SMS")
        grupoBotoes.addView(btnModoHost)
        grupoBotoes.addView(btnModoBot)
        grupoBotoes.addView(btnModoSms)
        barraModos.addView(grupoBotoes)

        barraModos.addView(TextView(ctx).apply {
            text = "Net"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(10) }
        })

        switchNet = SwitchCompat(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(4) }
        }
        barraModos.addView(switchNet)
        root.addView(barraModos)

        // ================= CONTEÚDO COM SCROLL =================
        val scroll = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            ).apply { topMargin = dp(12) }
        }
        val conteudo = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(conteudo)
        root.addView(scroll)

        // ---------- BLOCO HOST ----------
        viewHost = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.VISIBLE
        }

        val cardFila = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg("#0D2229", 14, "#164E63")
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        val filaTopo = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        filaTopo.addView(TextView(ctx).apply {
            text = "● Fila em Tempo Real"
            setTextColor(Color.parseColor("#10B981"))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        tvBadgeAgenteSim = TextView(ctx).apply {
            text = "📱 — • SIM —"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            background = cardBg("#102A3A", 12, "#0EA5E9")
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        filaTopo.addView(tvBadgeAgenteSim)
        cardFila.addView(filaTopo)

        val filaMeio = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        tvPedidoResumo = TextView(ctx).apply {
            text = "Sem pedidos em curso"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        filaMeio.addView(tvPedidoResumo)
        tvCronometroPedido = TextView(ctx).apply {
            text = "00:00:00"
            setTextColor(Color.parseColor("#10B981"))
            textSize = 13f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
        }
        filaMeio.addView(tvCronometroPedido)
        cardFila.addView(filaMeio)

        progressPedido = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(6)
            ).apply { topMargin = dp(10) }
        }
        cardFila.addView(progressPedido)

        val filaRodape = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        btnTrocarAgente = Button(ctx).apply {
            text = "Trocar ⇄"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#F8FAFC"))
            background = cardBg("#1E293B", 8)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(34)
            )
        }
        filaRodape.addView(btnTrocarAgente)
        filaRodape.addView(Space(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        btnVerFila = TextView(ctx).apply {
            text = "Ver Fila (0) →"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        filaRodape.addView(btnVerFila)
        cardFila.addView(filaRodape)
        viewHost.addView(cardFila)

        tvTituloAgentes = TextView(ctx).apply {
            text = "Agentes (0)"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        }
        viewHost.addView(tvTituloAgentes)

        containerAgentes = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        viewHost.addView(containerAgentes)
        conteudo.addView(viewHost)

        // ---------- BLOCO BOT ----------
        viewBot = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = cardBg("#0F172A", 14)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        viewBot.addView(TextView(ctx).apply {
            text = "IDENTIDADE DESTE EXECUTOR"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
        })
        viewBot.addView(TextView(ctx).apply {
            text = "Define o mesmo código cadastrado na Cell Mãe (ex: BOT1, BOT2)."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        })
        val botRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        etAgenteId = EditText(ctx).apply {
            hint = "Ex: AGENTE_1"
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            background = cardBg("#070B14", 8)
            setPadding(dp(12), 0, dp(12), 0)
            textSize = 13f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
        }
        botRow.addView(etAgenteId)
        btnDefinirAgente = Button(ctx).apply {
            text = "Definir"
            isAllCaps = false
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#070B14"))
            background = cardBg("#10B981", 8)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(42)
            ).apply { marginStart = dp(8) }
        }
        botRow.addView(btnDefinirAgente)
        viewBot.addView(botRow)
        conteudo.addView(viewBot)

        // ---------- BLOCO SMS ----------
        viewSms = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = cardBg("#0F172A", 14)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        viewSms.addView(TextView(ctx).apply {
            text = "Sincronização por SMS"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        })
        tvResumoSms = TextView(ctx).apply {
            text = "Net: 0 • SMS Env: 0 • Rec: 0"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        viewSms.addView(tvResumoSms)

        val smsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        etNumeroSms = EditText(ctx).apply {
            hint = "Número do outro telemóvel"
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            background = cardBg("#070B14", 8)
            setPadding(dp(12), 0, dp(12), 0)
            textSize = 13f
            inputType = InputType.TYPE_CLASS_PHONE
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
        }
        smsRow.addView(etNumeroSms)
        btnGuardarSms = Button(ctx).apply {
            text = "GUARDAR"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#070B14"))
            background = cardBg("#38BDF8", 8)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(42)
            ).apply { marginStart = dp(8) }
        }
        smsRow.addView(btnGuardarSms)
        viewSms.addView(smsRow)

        switchEnviarSmsAuto = SwitchCompat(ctx).apply {
            text = "Enviar dados automaticamente"
            setTextColor(Color.parseColor("#E2E8F0"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        viewSms.addView(switchEnviarSmsAuto)

        switchReceberSmsAuto = SwitchCompat(ctx).apply {
            text = "Receber dados automaticamente"
            setTextColor(Color.parseColor("#E2E8F0"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        viewSms.addView(switchReceberSmsAuto)

        btnSincronizarAgora = Button(ctx).apply {
            text = "SINCRONIZAR AGORA"
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#070B14"))
            background = cardBg("#10B981", 10)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(44)
            ).apply { topMargin = dp(12) }
        }
        viewSms.addView(btnSincronizarAgora)
        conteudo.addView(viewSms)

        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        configurarEventos()
        selecionarModo("HOST")
        carregarPreferenciasReais()
        sincronizarDoFirebase()
    }

    override fun onResume() {
        super.onResume()
        mainHandler.post(tickRunnable)
    }

    override fun onPause() {
        super.onPause()
        mainHandler.removeCallbacks(tickRunnable)
    }

    private fun configurarEventos() {
        btnModoHost.setOnClickListener { selecionarModo("HOST") }
        btnModoBot.setOnClickListener { selecionarModo("BOT") }
        btnModoSms.setOnClickListener { selecionarModo("SMS") }

        switchNet.setOnCheckedChangeListener { _, ativo ->
            prefsDados.edit().putBoolean("internet_sync_ativo", ativo).apply()
            tvStatusConexao.text = if (ativo) "● Conectado" else "● Desligado"
            if (ativo) sincronizarDoFirebase()
        }

        btnDefinirAgente.setOnClickListener {
            val bruto = etAgenteId.text.toString().trim()
            if (bruto.isNotEmpty()) {
                val novoId = AgentClusterManager.normalizarAgenteId(bruto)
                prefsDados.edit().putString("agente_id", novoId).apply()
                etAgenteId.setText(novoId)
                tvSubtituloConexao.text = "Executor ($novoId)"
                Toast.makeText(requireContext(), "Identidade definida: $novoId", Toast.LENGTH_SHORT).show()
            }
        }

        btnGuardarSms.setOnClickListener {
            val numero = etNumeroSms.text.toString().trim()
            prefsSync.edit().putString("numero_outro_telemovel", numero).apply()
            Toast.makeText(requireContext(), "Número guardado", Toast.LENGTH_SHORT).show()
        }

        switchEnviarSmsAuto.setOnCheckedChangeListener { _, checked ->
            prefsSync.edit().putBoolean("enviar_dados_auto", checked).apply()
        }

        switchReceberSmsAuto.setOnCheckedChangeListener { _, checked ->
            prefsSync.edit().putBoolean("receber_dados_auto", checked).apply()
        }

        btnSincronizarAgora.setOnClickListener {
            InternetSyncManager.sincronizarCentralInternet(requireContext()) {
                mainHandler.post { sincronizarDoFirebase() }
            }
            Toast.makeText(requireContext(), "Sincronização iniciada", Toast.LENGTH_SHORT).show()
        }

        btnTrocarAgente.setOnClickListener {
            if (listaAgentes.isEmpty()) {
                Toast.makeText(requireContext(), "Nenhum agente online no Firebase", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            indiceTroca = (indiceTroca + 1) % listaAgentes.size
            val escolhido = listaAgentes[indiceTroca]
            val sim = if (escolhido.sim1Usados <= escolhido.sim2Usados) 1 else 2
            tvBadgeAgenteSim.text = "📱 ${escolhido.id} • SIM $sim"
        }

        btnVerFila.setOnClickListener {
            Toast.makeText(requireContext(), "Fila atual: $totalPendentes pendente(s)", Toast.LENGTH_SHORT).show()
        }
    }

    private fun selecionarModo(modo: String) {
        viewHost.visibility = if (modo == "HOST") View.VISIBLE else View.GONE
        viewBot.visibility = if (modo == "BOT") View.VISIBLE else View.GONE
        viewSms.visibility = if (modo == "SMS") View.VISIBLE else View.GONE

        fun estilo(btn: Button, ativo: Boolean) {
            btn.background = if (ativo) cardBg("#1E293B", 8) else null
            btn.setTextColor(Color.parseColor(if (ativo) "#38BDF8" else "#94A3B8"))
        }

        estilo(btnModoHost, modo == "HOST")
        estilo(btnModoBot, modo == "BOT")
        estilo(btnModoSms, modo == "SMS")

        tvSubtituloConexao.text = when (modo) {
            "HOST" -> "HOST • Central"
            "BOT" -> "Executor (${AgentClusterManager.obterMeuAgenteId(requireContext())})"
            else -> "SMS • Canal Secundário"
        }
    }

    private fun carregarPreferenciasReais() {
        val netAtivo = InternetSyncManager.internetAtiva(requireContext())
        switchNet.isChecked = netAtivo
        tvStatusConexao.text = if (netAtivo) "● Conectado" else "● Desligado"

        etAgenteId.setText(AgentClusterManager.obterMeuAgenteId(requireContext()))
        etNumeroSms.setText(prefsSync.getString("numero_outro_telemovel", ""))
        switchEnviarSmsAuto.isChecked = prefsSync.getBoolean("enviar_dados_auto", false)
        switchReceberSmsAuto.isChecked = prefsSync.getBoolean("receber_dados_auto", false)

        val netEnviados = prefsSync.getInt("net_total_enviados", 0)
        val smsEnviados = prefsSync.getInt("sms_total_enviados", 0)
        val smsRecebidos = prefsSync.getInt("sms_total_recebidos", 0)
        tvResumoSms.text = "Net: $netEnviados • SMS Env: $smsEnviados • Rec: $smsRecebidos"
    }

    private fun sincronizarDoFirebase() {
        if (!InternetSyncManager.internetAtiva(requireContext())) return
        val baseUrl = InternetSyncManager.obterBaseUrl(requireContext())

        executor.execute {
            try {
                val agentesJson = lerJsonGet("$baseUrl/ngsync_agents.json")
                val novosAgentes = mutableListOf<AgenteOnlineRemoto>()
                if (agentesJson != null) {
                    val keys = agentesJson.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val obj = agentesJson.optJSONObject(k) ?: continue
                        novosAgentes.add(
                            AgenteOnlineRemoto(
                                id = obj.optString("agenteId", k),
                                sim1Usados = obj.optInt("sim1Usados", 0),
                                sim2Usados = obj.optInt("sim2Usados", 0),
                                filaTamanho = obj.optInt("filaTamanho", 0),
                                emExecucao = obj.optBoolean("emExecucao", false),
                                lastSeen = obj.optLong("lastSeen", 0L)
                            )
                        )
                    }
                }

                val sendJson = lerJsonGet("$baseUrl/ngsync_send.json")
                var reservado: PedidoFilaRemoto? = null
                var pendentes = 0
                if (sendJson != null) {
                    val keys = sendJson.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val obj = sendJson.optJSONObject(k) ?: continue
                        val status = obj.optString("status", "")
                        if (status == "PENDENTE") {
                            pendentes++
                        } else if (status == "RESERVADO" && reservado == null) {
                            reservado = PedidoFilaRemoto(
                                id = obj.optString("id", k),
                                numero = obj.optString("numero", ""),
                                megas = obj.optInt("megas", 0),
                                nomeCliente = obj.optString("nomeCliente", ""),
                                agenteId = obj.optString("agenteId", ""),
                                sim = obj.optInt("sim", 1).coerceIn(1, 2),
                                status = status,
                                recebidoEm = obj.optLong(
                                    "recebidoEm",
                                    obj.optLong("criadoEm", System.currentTimeMillis())
                                )
                            )
                        }
                    }
                }

                mainHandler.post {
                    listaAgentes.clear()
                    listaAgentes.addAll(novosAgentes)
                    pedidoAtual = reservado
                    totalPendentes = pendentes
                    renderizarEstadoReal()
                }
            } catch (_: Exception) {
                // Mantém UI estável se a rede móvel oscilar
            }
        }
    }

    private fun renderizarEstadoReal() {
        tvTituloAgentes.text = "Agentes (${listaAgentes.size})"
        btnVerFila.text = "Ver Fila ($totalPendentes) →"

        val atual = pedidoAtual
        if (atual != null) {
            val agenteLabel = atual.agenteId.ifBlank { "—" }
            tvBadgeAgenteSim.text = "📱 $agenteLabel • SIM ${atual.sim}"
            val sufixoNome = if (atual.nomeCliente.isNotBlank()) " (${atual.nomeCliente})" else ""
            tvPedidoResumo.text = "${atual.numero}$sufixoNome • ${atual.megas} MB"
        } else {
            tvBadgeAgenteSim.text = "📱 — • SIM —"
            tvPedidoResumo.text = "Sem pedidos em curso"
            tvCronometroPedido.text = "00:00:00"
            progressPedido.progress = 0
        }

        containerAgentes.removeAllViews()
        val agora = System.currentTimeMillis()
        for (ag in listaAgentes) {
            val online = (agora - ag.lastSeen) < 120_000L
            val estado = when {
                ag.emExecucao -> "A processar"
                online -> "Online"
                else -> "Offline"
            }
            val tv = TextView(requireContext()).apply {
                text = "${ag.id}  |  SIM1: ${ag.sim1Usados}  •  SIM2: ${ag.sim2Usados}  |  $estado"
                setTextColor(Color.parseColor("#E2E8F0"))
                textSize = 12f
                background = cardBg("#0F172A", 10)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            containerAgentes.addView(tv, lp)
        }
    }

    private fun atualizarCronometro() {
        val atual = pedidoAtual ?: return
        val elapsedSec = ((System.currentTimeMillis() - atual.recebidoEm) / 1000L).coerceAtLeast(0L)
        val h = elapsedSec / 3600
        val m = (elapsedSec % 3600) / 60
        val s = elapsedSec % 60
        tvCronometroPedido.text = String.format("%02d:%02d:%02d", h, m, s)
        progressPedido.progress = ((elapsedSec % 30) * 100 / 30).toInt()
    }

    private fun lerJsonGet(urlStr: String): JSONObject? {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        return try {
            if (conn.responseCode == 200) {
                val body = conn.inputStream.bufferedReader().readText()
                if (body.isBlank() || body == "null") null else JSONObject(body)
            } else null
        } finally {
            conn.disconnect()
        }
    }
}
