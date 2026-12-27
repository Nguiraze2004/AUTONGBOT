package com.nguiraze.net

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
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

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_conexoes_dashboard, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        viewHost = view.findViewById(R.id.viewHost)
        viewBot = view.findViewById(R.id.viewBot)
        viewSms = view.findViewById(R.id.viewSms)

        btnModoHost = view.findViewById(R.id.btnModoHost)
        btnModoBot = view.findViewById(R.id.btnModoBot)
        btnModoSms = view.findViewById(R.id.btnModoSms)
        switchNet = view.findViewById(R.id.switchNet)

        tvSubtituloConexao = view.findViewById(R.id.tvSubtituloConexao)
        tvStatusConexao = view.findViewById(R.id.tvStatusConexao)
        tvBadgeAgenteSim = view.findViewById(R.id.tvBadgeAgenteSim)
        tvPedidoResumo = view.findViewById(R.id.tvPedidoResumo)
        tvCronometroPedido = view.findViewById(R.id.tvCronometroPedido)
        progressPedido = view.findViewById(R.id.progressPedido)
        btnTrocarAgente = view.findViewById(R.id.btnTrocarAgente)
        btnVerFila = view.findViewById(R.id.btnVerFila)
        tvTituloAgentes = view.findViewById(R.id.tvTituloAgentes)
        containerAgentes = view.findViewById(R.id.containerAgentes)

        etAgenteId = view.findViewById(R.id.etAgenteId)
        btnDefinirAgente = view.findViewById(R.id.btnDefinirAgente)

        tvResumoSms = view.findViewById(R.id.tvResumoSms)
        etNumeroSms = view.findViewById(R.id.etNumeroSms)
        btnGuardarSms = view.findViewById(R.id.btnGuardarSms)
        switchEnviarSmsAuto = view.findViewById(R.id.switchEnviarSmsAuto)
        switchReceberSmsAuto = view.findViewById(R.id.switchReceberSmsAuto)
        btnSincronizarAgora = view.findViewById(R.id.btnSincronizarAgora)

        configurarEventos()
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
                // 1) Lê agentes reais de ngsync_agents.json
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

                // 2) Lê fila real de ngsync_send.json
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
                setTextColor(0xFFE2E8F0.toInt())
                textSize = 12f
                setPadding(24, 20, 24, 20)
                setBackgroundColor(0xFF0F172A.toInt())
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = 12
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
