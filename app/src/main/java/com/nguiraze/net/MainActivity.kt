package com.nguiraze.net

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import java.util.Locale
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.Build

// ============================================================
// 1. MODELOS
// ============================================================

data class PedidoFila(
    val id: String,
    val numeroCliente: String,
    val megas: Int,
    val hora: String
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
    val simTag: String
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

    // -------------------- CONTROLO DOS SIMs --------------------

    private var simSelecionado = 1
    private var sim1Usados = 0
    private var sim2Usados = 0
    private val limiteSim = 10

    private var filtroConclusao = "Todos"
    private var filaPausada = false
    private var metaGb = 10

    private val preferencias by lazy {
        getSharedPreferences("nguiraze_net_dados", Context.MODE_PRIVATE)
    }
    // ESTADO DO EXECUTOR LOCAL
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

// AVISO DE TRANSFERÊNCIA TERMINADA
private val ussdTerminadoReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {

        if (intent?.action != "com.nguiraze.net.USSD_TERMINADO") return

        sincronizarEstadoUssd()
        processarProximaFilaSePossivel()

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
        if (
    ActivityCompat.checkSelfPermission(
        this,
        Manifest.permission.RECEIVE_SMS
    ) != PackageManager.PERMISSION_GRANTED
) {
    ActivityCompat.requestPermissions(
        this,
        arrayOf(Manifest.permission.RECEIVE_SMS),
        1001
    )
        }

        carregarContadores()
        verificarNovoDia()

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
        navegarPara("Início")
    }

    override fun onResume() {
        super.onResume()
        verificarNovoDia()
        sincronizarEstadoUssd()
        processarProximaFilaSePossivel()
        if (::content.isInitialized) {
            navegarPara(abaAtual)
        }
    }

    override fun onStart() {
        super.onStart()

        val filtro = IntentFilter("com.nguiraze.net.USSD_TERMINADO")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(
                ussdTerminadoReceiver,
                filtro,
                Context.RECEIVER_NOT_EXPORTED
            )
        } else {
            registerReceiver(ussdTerminadoReceiver, filtro)
        }
    }

    override fun onStop() {
        unregisterReceiver(ussdTerminadoReceiver)
        super.onStop()
    }
    // ============================================================
    // 4. NAVEGAÇÃO E SINCRONIZAÇÃO USSD
    // ============================================================

    
private fun navegarPara(aba: String) {
    abaAtual = aba
    sincronizarEstadoUssd()
    content.removeAllViews()

    when (aba) {
        "Início" -> telaInicio()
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


    private fun sincronizarEstadoUssd() {
        val ativoNoServico = ussdPedidoPrefs.getBoolean("ativo", false)
        val estadoUssd = ussdDebugPrefs.getString("ultimo_estado_ussd", "") ?: ""
        val assinaturaAtual = ussdDebugPrefs.getString("ultima_assinatura", "") ?: ""
        val ultimaAssinaturaProcessada = preferencias.getString("ultima_assinatura_processada", "") ?: ""
        val ultimoResultado = ussdDebugPrefs.getString("ultimo_resultado", "") ?: ""

        val pedidoAtual = pedidoEmCurso
        val simDoPedido = ussdPedidoPrefs.getInt("sim", simSelecionado).coerceIn(1, 2)
        val horaAtual = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

        if (estadoUssd == "CONCLUIDO" && assinaturaAtual.isNotBlank() && assinaturaAtual != ultimaAssinaturaProcessada) {
            val partes = assinaturaAtual.split("-")
            val num = partes.getOrNull(0)?.takeIf { it.isNotBlank() }
                ?: (pedidoAtual?.numeroCliente ?: (ussdPedidoPrefs.getString("numero", "") ?: "Desconhecido"))
            val mb = partes.getOrNull(1)?.toIntOrNull()
                ?: (pedidoAtual?.megas ?: ussdPedidoPrefs.getInt("megas", 0))

            concluidos.add(
                0,
                TransacaoConcluida(
                    numeroCliente = num,
                    megas = mb,
                    valorMT = calcularValorEstimadoMT(mb),
                    hora = pedidoAtual?.hora ?: horaAtual,
                    simInfo = "SIM $simDoPedido",
                    status = "Entregue"
                )
            )

            if (simDoPedido == 1) sim1Usados++ else sim2Usados++
            guardarContadores()

            preferencias.edit()
                .putString("ultima_assinatura_processada", assinaturaAtual)
                .apply()

            ussdDebugPrefs.edit()
                .putString("ultimo_estado_ussd", "PROCESSADO")
                .apply()

            pedidoEmCurso = null
            Toast.makeText(this, "Transferência concluída: $mb MB para $num", Toast.LENGTH_SHORT).show()
        
        } else if (
            estadoUssd == "SEM_CONFIRMACAO_SUCESSO" ||
            estadoUssd == "INCERTO_OU_FALHA" ||
            estadoUssd == "ENCERRADO_TIMEOUT" ||
            estadoUssd == "FALHOU" ||
            estadoUssd == "INCERTO"
        ) {

            val num = pedidoAtual?.numeroCliente
                ?: (ussdPedidoPrefs.getString("numero", "") ?: "").ifBlank { "Desconhecido" }
            val mb = pedidoAtual?.megas ?: ussdPedidoPrefs.getInt("megas", 0)
            val statusFinal = when (estadoUssd) {
    "INCERTO_OU_FALHA", "INCERTO" -> "Incerto"
    else -> "Falhou"
            }
            val chaveFalha = "$estadoUssd|$num|$mb|$ultimoResultado"
            val ultimaChaveFalha = preferencias.getString("ultima_chave_falha_ussd", "") ?: ""

            if (chaveFalha != ultimaChaveFalha && (pedidoAtual != null || mb > 0)) {
                concluidos.add(
                    0,
                    TransacaoConcluida(
                        numeroCliente = num,
                        megas = mb,
                        valorMT = calcularValorEstimadoMT(mb),
                        hora = pedidoAtual?.hora ?: horaAtual,
                        simInfo = "SIM $simDoPedido",
                        status = statusFinal
                    )
                )
                preferencias.edit()
                    .putString("ultima_chave_falha_ussd", chaveFalha)
                    .apply()
            }

            ussdDebugPrefs.edit()
                .putString("ultimo_estado_ussd", "PROCESSADO")
                .apply()

            pedidoEmCurso = null
        } else if (!ativoNoServico && pedidoEmCurso != null) {
            val timestampPedido = ussdPedidoPrefs.getLong("timestamp", 0L)
            if (timestampPedido > 0L && System.currentTimeMillis() - timestampPedido > 2_000L) {
                pedidoEmCurso = null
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

    private fun processarProximaFilaSePossivel() {
    if (
    !executorLocalAtivo ||
    pedidoEmCurso != null ||
    filaPausada ||
    filaEspera.isEmpty()
) return

        val usadosAtivo = if (simSelecionado == 1) sim1Usados else sim2Usados
        if (usadosAtivo >= limiteSim) return

        val proximo = filaEspera.removeAt(0)
        pedidoEmCurso = proximo

        ussdPedidoPrefs.edit()
            .putBoolean("ativo", true)
            .putString("numero", proximo.numeroCliente)
            .putInt("megas", proximo.megas)
            .putInt("sim", simSelecionado)
            .putLong("timestamp", System.currentTimeMillis())
            .apply()

        Toast.makeText(
            this,
            "A iniciar próximo pedido da fila: ${proximo.numeroCliente} (${proximo.megas} MB)...",
            Toast.LENGTH_SHORT
        ).show()

        iniciarUssd("*162#", simSelecionado)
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

        // CABEÇALHO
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

        // CARTÃO DE RESUMO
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
                addView(txt("TOTAL", 10f, green, true).apply {
                    gravity = Gravity.CENTER
                })
                addView(txt("ATENDIDOS", 10f, green, true).apply {
                    gravity = Gravity.CENTER
                })
            }

            addView(
                pedidosCircle,
                LinearLayout.LayoutParams(dp(140), dp(140)).apply {
                    leftMargin = dp(12)
                }
            )
        }

        content.addView(summaryCard)

        // ATALHOS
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
            Triple("◉", "Meta", {
                Toast.makeText(
                    this,
                    "Meta diária: $metaGb GB",
                    Toast.LENGTH_SHORT
                ).show()
            })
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

        // CABEÇALHO DOS SIMs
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

        // CARTÕES SIM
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
                addView(txt("$usados/$limiteSim", 22f, white, true))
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

        // FILA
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
                        processarProximaFilaSePossivel()
                    }
                    navegarPara("Início")
                },
                LinearLayout.LayoutParams(dp(95), dp(32))
            )
        }

        content.addView(filaBar)

        // ÚLTIMOS PEDIDOS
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
    // 6. TELA FILA E EXECUTOR
    // ============================================================

    private fun telaFilaExecutores() {
        
// CABEÇALHO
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

// TÍTULO OCUPA O ESPAÇO DISPONÍVEL
topBar.addView(
    titulo,
    LinearLayout.LayoutParams(0, -2, 1f)
)

// BOTÃO TABELA
topBar.addView(
    txt("▣", 20f, lightBlue, true).apply {
        setPadding(dp(8), dp(8), dp(8), dp(8))
        setOnClickListener {
            navegarPara("Tabela")
        }
    }
)

// BOTÃO PAGAMENTOS
topBar.addView(
    txt("$", 20f, yellow, true).apply {
        setPadding(dp(8), dp(8), dp(8), dp(8))
        setOnClickListener {
            navegarPara("Pagamentos")
        }
    }
)

content.addView(topBar)


        // PESQUISA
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

        // INDICADORES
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

        // TÍTULO ENVIO MANUAL
        content.addView(
            txt("▶  ENVIO MANUAL", 11f, lightBlue, true).apply {
                setPadding(0, dp(12), 0, dp(8))
            }
        )

        // CAMPOS DE ENTRADA
        val numeroCampo = EditText(this).apply {
            hint = "▣  Número do cliente"
            setHintTextColor(lightBlue)
            setTextColor(white)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_PHONE
            isSingleLine = true
            setPadding(dp(16), 0, dp(12), 0)
            background = roundRect(Color.BLACK, borderBlue, 18)
        }

        val megasCampo = EditText(this).apply {
            hint = "⌁  Megabytes"
            setHintTextColor(lightBlue)
            setTextColor(white)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            setPadding(dp(16), 0, dp(12), 0)
            background = roundRect(Color.BLACK, borderBlue, 18)
        }

        // CARTÃO DE ENVIO
        val envioCard = cardBox(cardDark, borderBlue)

        envioCard.addView(
            txt("➤   Envio manual", 14f, white, true)
        )

        envioCard.addView(
            txt(
                "Preencha os dados para registar um pedido.",
                11f,
                lightBlue
            ).apply {
                setPadding(0, dp(4), 0, dp(12))
            }
        )

        envioCard.addView(
            txt("PACOTES RÁPIDOS", 10f, lightBlue, true)
        )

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
            View(this).apply {
                setBackgroundColor(borderBlue)
            },
            LinearLayout.LayoutParams(-1, dp(1)).apply {
                bottomMargin = dp(14)
            }
        )

        envioCard.addView(
            numeroCampo,
            LinearLayout.LayoutParams(-1, dp(46)).apply {
                bottomMargin = dp(14)
            }
        )

        envioCard.addView(
            megasCampo,
            LinearLayout.LayoutParams(-1, dp(46)).apply {
                bottomMargin = dp(6)
            }
        )

        envioCard.addView(
            txt(
                "Transfira entre 100MB a 10240MB (10GB).",
                10f,
                lightBlue
            ).apply {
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
                val hora = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                val novoPedido = PedidoFila(
                    id = System.currentTimeMillis().toString(),
                    numeroCliente = numero,
                    megas = megas,
                    hora = hora
                )

                val usadosAtivo = if (simSelecionado == 1) sim1Usados else sim2Usados

                if (usadosAtivo >= limiteSim) {
                    filaEspera.add(novoPedido)
                    Toast.makeText(
                        this,
                        "Limite do SIM $simSelecionado atingido ($limiteSim). Mude de SIM na aba SIMs.",
                        Toast.LENGTH_LONG
                    ).show()
                    navegarPara("Fila")
                    return@smallActionBtn
                }

                if (filaPausada) {
                    filaEspera.add(novoPedido)
                    Toast.makeText(
                        this,
                        "Fila pausada. Pedido guardado na fila de espera.",
                        Toast.LENGTH_SHORT
                    ).show()
                    navegarPara("Fila")
                    return@smallActionBtn
                }

                if (pedidoEmCurso == null) {
                    pedidoEmCurso = novoPedido

                    ussdPedidoPrefs.edit()
                        .putBoolean("ativo", true)
                        .putString("numero", novoPedido.numeroCliente)
                        .putInt("megas", novoPedido.megas)
                        .putInt("sim", simSelecionado)
                        .putLong("timestamp", System.currentTimeMillis())
                        .apply()

                    Toast.makeText(
                        this,
                        "A iniciar USSD *162# para ${novoPedido.numeroCliente} (SIM $simSelecionado)...",
                        Toast.LENGTH_SHORT
                    ).show()
                    navegarPara("Fila")
                    iniciarUssd("*162#", simSelecionado)
                } else {
                    filaEspera.add(novoPedido)
                    Toast.makeText(
                        this,
                        "Já existe uma ordem em curso. Pedido adicionado à fila.",
                        Toast.LENGTH_SHORT
                    ).show()
                    navegarPara("Fila")
                }
            }
        }

        envioCard.addView(
            despachar,
            LinearLayout.LayoutParams(-1, dp(42))
        )

        content.addView(envioCard)


        // EM CURSO
        content.addView(
            sectionHeaderWithTrash(
                "⌛  EM CURSO AGORA",
                if (pedidoEmCurso != null) 1 else 0
            ) {
                if (pedidoEmCurso != null) {
                    val num = pedidoEmCurso!!.numeroCliente
                    pedidoEmCurso = null
                    ussdPedidoPrefs.edit()
                        .putBoolean("ativo", false)
                        .apply()
                    Toast.makeText(this, "Ordem em curso ($num) removida.", Toast.LENGTH_SHORT).show()
                    processarProximaFilaSePossivel()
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
                addView(
                    txt("${pedidoEmCurso!!.numeroCliente} · ${pedidoEmCurso!!.megas} MB", 13f, white, true)
                )
                addView(txt("Aguardando confirmação da operadora.", 11f, yellow))
            }

            val btnPararCurso = smallActionBtn("⏹ Parar", red) {
                val num = pedidoEmCurso!!.numeroCliente
                pedidoEmCurso = null
                ussdPedidoPrefs.edit()
                    .putBoolean("ativo", false)
                    .apply()
                Toast.makeText(this, "Pedido $num interrompido.", Toast.LENGTH_SHORT).show()
                navegarPara("Fila")
            }

            linhaCurso.addView(infoCurso, LinearLayout.LayoutParams(0, -2, 1f))
            linhaCurso.addView(
                btnPararCurso,
                LinearLayout.LayoutParams(dp(74), dp(32)).apply {
                    leftMargin = dp(8)
                }
            )
            emCurso.addView(linhaCurso)
        }

        content.addView(emCurso)

        // FILA DE ESPERA E HISTÓRICO RECENTE (MODULAR)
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
                LinearLayout.LayoutParams(dp(38), dp(32)).apply {
                    leftMargin = dp(8)
                }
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
            LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(16)
            }
        )

        val lista = when (filtroConclusao) {
            "Todos" -> concluidos.toList()
            "Entregue" -> concluidos.filter { it.status == "Entregue" }
            "Falhou" -> concluidos.filter { it.status == "Falhou" }
            "Incerto" -> concluidos.filter { it.status == "Incerto" }
            else -> emptyList()
        }

        val mostrarFila = filtroConclusao == "Todos" ||
            filtroConclusao == "Em fila"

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
                        addView(
                            txt(
                                "${pedido.megas} MB · ${pedido.hora}",
                                11f,
                                lightBlue
                            )
                        )
                    }

                    addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(
                        pillBadge(
                            "Em fila",
                            yellow,
                            Color.rgb(55, 43, 12),
                            yellow
                        )
                    )
                }
                content.addView(linha)
            }
        }

        if (total == 0) {
            content.addView(
                cardBox(cardDark, borderBlue).apply {
                    addView(
                        txt(
                            "Não existem registos nesta categoria.",
                            13f,
                            lightBlue
                        )
                    )
                }
            )
        }
    }

    // ============================================================
    // 8. TELA DE GESTÃO DOS SIMs
    // ============================================================

    private fun telaSims() {

        // Cabeçalho
        content.addView(
            txt("Gestão de SIMs", 21f, white, true)
        )

        content.addView(
            txt("Gerir cartões, transferências e configurações", 12f, lightBlue)
                .apply {
                    setPadding(0, 0, 0, dp(14))
                }
        )

        val usadosAtivo =
            if (simSelecionado == 1) sim1Usados else sim2Usados

        val restantes = (limiteSim - usadosAtivo).coerceAtLeast(0)

        // ========================================================
        // CARTÃO SIM ATIVO
        // ========================================================

        val ativoBox = cardBox(
            Color.rgb(10, 38, 36),
            green
        ).apply {

            addView(
                txt(
                    "SIM $simSelecionado · ACTIVO",
                    18f,
                    green,
                    true
                )
            )

            addView(
                txt(
                    if (simSelecionado == 1)
                        "VODACOM · Slot 1"
                    else
                        "MOVITEL · Slot 2",
                    13f,
                    lightBlue
                )
            )

            addView(
                txt(
                    "Número do cartão",
                    12f,
                    lightBlue
                ).apply {
                    setPadding(0, dp(12), 0, dp(2))
                }
            )

            addView(
                txt(
                    "Número não configurado",
                    15f,
                    white,
                    true
                )
            )

            addView(
                txt(
                    "Transferências de hoje",
                    12f,
                    lightBlue
                ).apply {
                    setPadding(0, dp(12), 0, dp(4))
                }
            )

            addView(
                txt(
                    "$usadosAtivo / $limiteSim",
                    25f,
                    white,
                    true
                )
            )

            addView(
                txt(
                    "Restam $restantes transferências",
                    13f,
                    green,
                    true
                ).apply {
                    setPadding(0, dp(4), 0, dp(12))
                }
            )

            addView(
                smallActionBtn("Actualizar SIM activo", cyan) {
                    navegarPara("SIMs")
                },
                LinearLayout.LayoutParams(-1, dp(40))
            )
        }

        content.addView(ativoBox)

        // ========================================================
        // SEGUNDO SIM
        // ========================================================

        content.addView(
            txt("OUTRO CARTÃO SIM", 13f, lightBlue, true)
                .apply {
                    setPadding(0, dp(16), 0, dp(8))
                }
        )

        val outroNumero = if (simSelecionado == 1) 2 else 1
        val outrosUsados = if (outroNumero == 1) sim1Usados else sim2Usados
        val outroAtivo = simSelecionado == outroNumero

        val outroBox = cardBox(
            cardDark,
            borderBlue
        ).apply {

            addView(
                txt(
                    "SIM $outroNumero",
                    17f,
                    white,
                    true
                )
            )

            addView(
                txt(
                    if (outroNumero == 1)
                        "VODACOM · Slot 1"
                    else
                        "MOVITEL · Slot 2",
                    13f,
                    lightBlue
                )
            )

            addView(
                txt(
                    "Transferências: $outrosUsados / $limiteSim",
                    14f,
                    white,
                    true
                ).apply {
                    setPadding(0, dp(8), 0, dp(10))
                }
            )

            if (!outroAtivo) {
                addView(
                    smallActionBtn("Usar este SIM", green) {
                        simSelecionado = outroNumero
                        guardarContadores()
                        navegarPara("SIMs")
                    },
                    LinearLayout.LayoutParams(-1, dp(40))
                )
            }

            addView(
                smallActionBtn("Reiniciar contador", yellow) {
                    if (outroNumero == 1) {
                        sim1Usados = 0
                    } else {
                        sim2Usados = 0
                    }

                    guardarContadores()
                    navegarPara("SIMs")
                },
                LinearLayout.LayoutParams(-1, dp(40)).apply {
                    topMargin = dp(7)
                }
            )
        }

        content.addView(outroBox)

        // ========================================================
        // CONFIGURAÇÕES
        // ========================================================

        content.addView(
            txt("CONFIGURAÇÕES", 13f, lightBlue, true)
                .apply {
                    setPadding(0, dp(16), 0, dp(8))
                }
        )

        val configBox = cardBox(
            cardDark,
            borderBlue
        ).apply {

            addView(
                txt("Limite diário por SIM", 15f, white, true)
            )

            addView(
                txt(
                    "$limiteSim transferências por dia",
                    13f,
                    lightBlue
                ).apply {
                    setPadding(0, dp(4), 0, dp(12))
                }
            )

            addView(
                txt("Sobra automática de megabytes", 15f, white, true)
            )

            addView(
                txt(
                    "Configuração ainda não activada",
                    13f,
                    yellow
                ).apply {
                    setPadding(0, dp(4), 0, dp(12))
                }
            )

            addView(
                txt("Reinício dos contadores", 15f, white, true)
            )

            addView(
                txt(
                    "Todos os dias às 00:00",
                    13f,
                    lightBlue
                ).apply {
                    setPadding(0, dp(4), 0, 0)
                }
            )
        }

        content.addView(configBox)

        // ========================================================
        // DIAGNÓSTICO USSD
        // ========================================================

        content.addView(
            txt("DIAGNÓSTICO USSD", 13f, lightBlue, true)
                .apply {
                    setPadding(0, dp(16), 0, dp(8))
                }
        )

        val ultimaLeitura = ussdDebugPrefs.getString(
            "ultima_leitura",
            "Ainda não foi capturado nenhum texto USSD."
        ) ?: "Sem leitura"

        val ultimaJanela = ussdDebugPrefs.getString(
            "ultima_janela",
            "Nenhuma janela detectada"
        ) ?: "Desconhecida"

        val ultimoErroUssd = ussdDebugPrefs.getString(
            "ultimo_erro_ussd",
            "Nenhum erro registado"
        ) ?: "Nenhum erro registado"

        val ussdAtivoDiag = acessibilidadeAtiva()

        val diagnosticoBox = cardBox(
            cardDark,
            borderBlue
        ).apply {

            addView(
                txt("Estado do serviço", 14f, white, true)
            )

            addView(
                txt(
                    if (ussdAtivoDiag) "Acessibilidade activada" else "Acessibilidade desligada",
                    12f,
                    if (ussdAtivoDiag) green else yellow
                ).apply {
                    setPadding(0, dp(5), 0, dp(10))
                }
            )

            addView(
                txt("Aplicação detectada", 13f, white, true)
            )

            addView(
                txt(
                    ultimaJanela,
                    11f,
                    cyan
                ).apply {
                    setPadding(0, dp(4), 0, dp(10))
                }
            )

            addView(
                txt("Último detalhe / erro USSD", 13f, white, true)
            )

            addView(
                txt(
                    ultimoErroUssd,
                    11f,
                    yellow
                ).apply {
                    setPadding(0, dp(4), 0, dp(10))
                }
            )

            addView(
                txt("Último texto capturado", 13f, white, true)
            )

            addView(
                txt(
                    ultimaLeitura,
                    12f,
                    lightBlue
                ).apply {
                    setPadding(0, dp(6), 0, dp(12))
                }
            )

            addView(
                smallActionBtn("↻ Actualizar leitura", cyan) {
                    navegarPara("SIMs")
                },
                LinearLayout.LayoutParams(-1, dp(40))
            )
        }

        content.addView(diagnosticoBox)

        // Aviso final
        content.addView(
            txt(
                if (usadosAtivo >= limiteSim) {
                    "Limite atingido. Seleccione o outro SIM para continuar."
                } else {
                    "SIM seleccionado: $simSelecionado · Restam $restantes transferências."
                },
                12f,
                if (usadosAtivo >= limiteSim) yellow else lightBlue
            ).apply {
                setPadding(0, dp(12), 0, dp(16))
            }
        )
    }

    // ============================================================
    // 9. CONFIGURAÇÕES
    // ============================================================

    private fun telaConfig() {
        content.addView(txt("Configurações", 19f, white, true))

        content.addView(
            txt(
                "Ajustes do motor USSD e Acessibilidade",
                12f,
                lightBlue
            ).apply {
                setPadding(0, 0, 0, dp(12))
            }
        )

        content.addView(
            cardBox(cardDark, borderBlue).apply {
                addView(txt("Serviço de Acessibilidade USSD", 15f, white, true))
                addView(
                    txt(
                        "Toque para abrir as definições de acessibilidade do aparelho.",
                        12f,
                        lightBlue
                    )
                )
                setOnClickListener { abrirDefinicoesAcessibilidade() }
            }
        )

        content.addView(
            cardBox(cardDark, borderBlue).apply {
                addView(txt("Confirmação de transferências", 15f, white, true))
                addView(
                    txt(
                        "O aplicativo não deve marcar megas como entregues sem confirmação real da Vodacom.",
                        12f,
                        lightBlue
                    )
                )
            }
        )

        content.addView(
            cardBox(cardDark, borderBlue).apply {
                addView(txt("Meta diária", 15f, white, true))
                addView(txt("Meta actual: $metaGb GB", 13f, cyan, true))
            }
        )
    }

    // ============================================================
// TABELA DE PREÇOS
// ============================================================

private fun telaTabela() {

    val prefs = preferencias

    // Carregar pacotes guardados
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
        val dados = pacotes.joinToString(";") {
            "${it.first}:${it.second}"
        }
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

    // CABEÇALHO
    content.addView(
        txt("Tabela de preços", 20f, white, true)
    )

    content.addView(
        txt("Pacotes e custos de venda", 12f, lightBlue)
    )

    // CARTÃO PRINCIPAL
    val cartao = cardBox(cardDark, borderBlue)

    var expandida = true

    val titulo = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    titulo.addView(
        txt("☷", 23f, green, true)
    )

    val tituloTexto = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), 0, 0, 0)
    }

    tituloTexto.addView(
        txt("Tabela de preços", 17f, white, true)
    )

    val estado = txt(
        if (pacotes.isEmpty()) "● Sem pacotes"
        else "● ${pacotes.size} pacotes",
        13f,
        yellow
    )

    tituloTexto.addView(estado)

    titulo.addView(
        tituloTexto,
        LinearLayout.LayoutParams(0, -2, 1f)
    )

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

        estado.text = if (pacotes.isEmpty()) {
            "● Sem pacotes"
        } else {
            "● ${pacotes.size} pacotes"
        }

        if (pacotes.isEmpty()) {
            area.addView(
                txt(
                    "Nenhum pacote. Importa uma tabela ou adiciona um pacote.",
                    13f,
                    lightBlue
                )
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
            }

            informacao.addView(
                txt("${pacote.first} MT", 16f, white, true)
            )

            informacao.addView(
                txt("${pacote.second} MB", 13f, green)
            )

            linha.addView(
                informacao,
                LinearLayout.LayoutParams(0, -2, 1f)
            )

            linha.addView(
                smallActionBtn("Editar", cyan) {
                    abrirEditor?.invoke(indice)
                }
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

        // BOTÃO IMPORTAR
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
                    inputType = InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_FLAG_MULTI_LINE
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

                                if (preco != null && mb != null &&
                                    preco > 0 && mb > 0
                                ) {
                                    pacotes.removeAll { it.first == preco }
                                    pacotes.add(preco to mb)
                                    quantidade++
                                }
                            }
                        }

                        guardarPacotes()
                        atualizarLista()

                        Toast.makeText(
                            this@MainActivity,
                            "$quantidade pacotes importados",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .show()
            }
        }

        area.addView(importar)

        // ADICIONAR MANUALMENTE
        val adicionar = TextView(this).apply {
            text = "+  Adicionar pacote manualmente"
            textSize = 15f
            setTextColor(green)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(17), 0, dp(17))
            background = roundRect(bgTop, green, 18)

            setOnClickListener {
                abrirEditor?.invoke(null)
            }
        }

        val margem = LinearLayout.LayoutParams(-1, -2)
        margem.topMargin = dp(10)
        area.addView(adicionar, margem)

        // CUSTO POR PACOTE
        area.addView(
            txt(
                "Custo por pacote (um por linha: preço=custo, ex.: 10=7)",
                12f,
                lightBlue
            ).apply {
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
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE

            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?, start: Int, count: Int, after: Int
                ) {}

                override fun onTextChanged(
                    s: CharSequence?, start: Int, before: Int, count: Int
                ) {
                    prefs.edit().putString(
                        "tabela_custos",
                        s.toString()
                    ).apply()
                }

                override fun afterTextChanged(
                    s: android.text.Editable?
                ) {}
            })
        }

        area.addView(custos)

        // CUSTO POR GB
        area.addView(
            txt(
                "Custo por GB para os pacotes que não estão acima (MT)",
                12f,
                lightBlue
            ).apply {
                setPadding(0, dp(15), 0, dp(6))
            }
        )

        val custoGb = campo(
            "Ex: 12",
            prefs.getString("tabela_custo_gb", "") ?: ""
        )

        custoGb.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(
                s: CharSequence?, start: Int, count: Int, after: Int
            ) {}

            override fun onTextChanged(
                s: CharSequence?, start: Int, before: Int, count: Int
            ) {
                prefs.edit().putString(
                    "tabela_custo_gb",
                    s.toString()
                ).apply()
            }

            override fun afterTextChanged(
                s: android.text.Editable?
            ) {}
        })

        area.addView(custoGb)
    }

    // EDITAR OU ADICIONAR PACOTE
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
            .setTitle(
                if (indice == null) "Adicionar pacote"
                else "Editar pacote"
            )
            .setView(formulario)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->

                val preco = precoCampo.text.toString().toIntOrNull()
                val mb = mbCampo.text.toString().toIntOrNull()

                if (preco != null && mb != null && preco > 0 && mb > 0) {

                    if (indice == null) {
                        pacotes.add(preco to mb)
                    } else {
                        pacotes[indice] = preco to mb
                    }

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
    // TELA DE PAGAMENTOS (RESUMO & HISTÓRICO / CONFIGURAÇÕES)
    // ============================================================

    private fun telaPagamentos() {
        val prefs = preferencias
        var abaPagamentos = "Resumo & Histórico"

        fun decodificarPag(texto: String): String = try {
            String(android.util.Base64.decode(texto, android.util.Base64.DEFAULT), Charsets.UTF_8)
        } catch (_: Exception) { "" }

        fun codificarPag(texto: String): String =
            android.util.Base64.encodeToString(texto.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)

        fun eMpesaPag(nome: String): Boolean =
            nome.lowercase().let { it.contains("mpesa") || it.contains("m-pesa") }

        fun eEmolaPag(nome: String): Boolean =
            nome.lowercase().let { it.contains("e-mola") || it.contains("emola") }

        fun estadoConfirmadoPag(estado: String): Boolean =
            estado.uppercase() in listOf("CONFIRMADO", "CONFIRMADA", "RECEBIDO", "VERIFICADO", "PAGO")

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
                    if (preco != null && megas != null && kotlin.math.abs(preco - montante) < 0.01) {
                        return megas
                    }
                }
            }
            return 0
        }

        fun despacharDoPagamento(numero: String, megas: Int) {
            val limpo = numero.filter { it.isDigit() }.let {
                if (it.length == 12 && it.startsWith("258")) it.removePrefix("258") else it
            }
            if (limpo.length < 9 || megas <= 0) {
                Toast.makeText(this, "Dados insuficientes para enviar megas.", Toast.LENGTH_SHORT).show()
                return
            }
            val hora = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            val novoPedido = PedidoFila(
                id = System.currentTimeMillis().toString(),
                numeroCliente = limpo,
                megas = megas,
                hora = hora
            )
            if (pedidoEmCurso == null && !filaPausada && (if (simSelecionado == 1) sim1Usados else sim2Usados) < limiteSim) {
                pedidoEmCurso = novoPedido
                ussdPedidoPrefs.edit()
                    .putBoolean("ativo", true)
                    .putString("numero", novoPedido.numeroCliente)
                    .putInt("megas", novoPedido.megas)
                    .putInt("sim", simSelecionado)
                    .putLong("timestamp", System.currentTimeMillis())
                    .apply()
                iniciarUssd("*162#", simSelecionado)
            } else {
                filaEspera.add(novoPedido)
                Toast.makeText(this, "Adicionado à fila: $limpo (${megas} MB).", Toast.LENGTH_SHORT).show()
            }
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

        // CABEÇALHO SUPERIOR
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

        // FAIXA MAPA DE DADOS DO CLIENTE (1 -> 6)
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

        // DOIS SEPARADORES: RESUMO & HISTÓRICO | CONFIGURAÇÕES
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

        val containerAba = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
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
                addView(
                    txt("DADOS DAS OPERADORAS", 14f, white, true),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                addView(
                    smallActionBtn("Guardar", green) {
                        prefs.edit()
                            .putString("pag_mpesa_numero", mpNumCampo.text.toString().trim())
                            .putString("pag_mpesa_nome", mpNomeCampo.text.toString().trim())
                            .putString("pag_emola_numero", emNumCampo.text.toString().trim())
                            .putString("pag_emola_nome", emNomeCampo.text.toString().trim())
                            .apply()
                        Toast.makeText(this, "Dados das operadoras guardados.", Toast.LENGTH_SHORT).show()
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
                row.addView(android.widget.Switch(this).apply {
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
                    val est = p[5].uppercase()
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
                        txt(valorStr, 15f, corValor, true).apply {
                            setPadding(0, dp(4), 0, 0)
                        }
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

                val q = campoBusca.text.toString().trim().lowercase()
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
                            pessoa.lowercase().contains(q) ||
                            op.lowercase().contains(q) ||
                            sms.lowercase().contains(q) ||
                            p[2].lowercase().contains(q) ||
                            num.contains(q) ||
                            ref.lowercase().contains(q)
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
                    filtrados.forEach { reg ->
                        val p = reg.split("|")
                        val idReg = p[0]
                        val op = p[1]
                        val valStr = p[2]
                        val pessoa = decodificarPag(p[3])
                        val sms = decodificarPag(p[4])
                        val est = p[5].uppercase()
                        val num = extrairNumeroPag(op, sms).ifBlank {
                            pessoa.filter { it.isDigit() }.takeIf { it.length >= 9 } ?: ""
                        }
                        val mb = procurarPacotePag(valStr)
                        val ref = extrairRefPag(sms)

                        val cardItem = cardBox(cardNavy, borderBlue)
                        cardItem.addView(
                            txt("${op.uppercase()} · $valStr MT · $est", 13f, if (estadoConfirmadoPag(est)) green else yellow, true)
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
                val hCol = LinearLayout(this@MainActivity).apply {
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
            }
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
                    abrirModalNovoComprovativo {
                        renderizarAbaResumoHistorico()
                    }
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

            campoBusca.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    atualizarListaComprovativos()
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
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


    // =================================================
    // 1. DADOS DAS OPERADORAS
    // =================================================

    val dados = novaSecao(
        "▣  DADOS DAS OPERADORAS",
        "Configura os números que recebem os pagamentos."
    )

    dados.addView(
        txt("M-PESA", 14f, green, true)
    )

    dados.addView(
        campoPagamento(
            "pag_mpesa_numero",
            "Número M-Pesa",
            "Ex: 84xxxxxxx",
            true
        )
    )

    dados.addView(
        campoPagamento(
            "pag_mpesa_nome",
            "Nome M-Pesa",
            "Nome registado na conta"
        )
    )

    dados.addView(
        txt("E-MOLA", 14f, cyan, true).apply {
            setPadding(0, dp(15), 0, dp(5))
        }
    )

    dados.addView(
        campoPagamento(
            "pag_emola_numero",
            "Número E-Mola",
            "Ex: 86xxxxxxx",
            true
        )
    )

    dados.addView(
        campoPagamento(
            "pag_emola_nome",
            "Nome E-Mola",
            "Nome registado na conta"
        )
    )

    content.addView(dados)

    // =================================================
    // 2. VINCULAÇÃO DAS OPERADORAS
    // =================================================

    val vinculacao = novaSecao(
        "🔗  VERIFICAÇÃO AUTOMÁTICA",
        "Estado de ligação das contas de pagamento."
    )

    fun linhaVinculacao(
        nome: String,
        chave: String,
        cor: Int
    ) {
        val linha = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(5))
        }

        val informacao = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        informacao.addView(
            txt(nome, 14f, white, true)
        )

        informacao.addView(
            txt(
                "● Não vinculado",
                12f,
                yellow
            )
        )

        linha.addView(
            informacao,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        linha.addView(
            smallActionBtn("Vincular", cor) {
                Toast.makeText(
                    this@MainActivity,
                    "A ligação automática ainda precisa de integração.",
                    Toast.LENGTH_LONG
                ).show()
            }
        )

        vinculacao.addView(linha)
    }

    linhaVinculacao("M-Pesa", "mpesa", green)
    linhaVinculacao("E-Mola", "emola", cyan)

    content.addView(vinculacao)

    // =================================================
    // 3. OPÇÕES AUTOMÁTICAS
    // =================================================

    val opcoes = novaSecao(
        "⚙  OPÇÕES AUTOMÁTICAS",
        "Define como o sistema deverá trabalhar."
    )

    fun adicionarOpcao(
        titulo: String,
        descricao: String,
        chave: String
    ) {
        val linha = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }

        val textos = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        textos.addView(
            txt(titulo, 13f, white, true)
        )

        textos.addView(
            txt(descricao, 11f, lightBlue)
        )

        linha.addView(
            textos,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        val interruptor = android.widget.Switch(this).apply {
            isChecked = prefs.getBoolean(chave, false)

            setOnCheckedChangeListener { _, marcado ->
                prefs.edit().putBoolean(chave, marcado).apply()
            }
        }

        linha.addView(interruptor)
        opcoes.addView(linha)
    }

    adicionarOpcao(
        "Confirmar número de destino",
        "Verificar o número indicado no pagamento.",
        "pag_confirmar_destino"
    )

    adicionarOpcao(
        "Processar E-Mola pelo conteúdo",
        "Permitir leitura do conteúdo da transação.",
        "pag_emola_conteudo"
    )

    adicionarOpcao(
        "SMS de recuperação",
        "Usar SMS quando não houver confirmação no grupo.",
        "pag_sms_resgate"
    )

    content.addView(opcoes)

    // =================================================
    // 4. REGISTAR COMPROVATIVO
    // =================================================

    val manual = novaSecao(
        "▤  COMPROVATIVO MANUAL",
        "Regista um comprovativo para análise."
    )

    val operadora = campoPagamento(
        "pag_manual_operadora",
        "Operadora",
        "M-Pesa ou E-Mola"
    )

    val valor = campoPagamento(
        "pag_manual_valor",
        "Valor recebido",
        "Ex: 100 MT",
        true
    )

    val remetente = campoPagamento(
        "pag_manual_remetente",
        "Número ou nome do remetente",
        "Número ou nome"
    )

    val comprovativo = EditText(this).apply {
        hint = "Cola aqui o texto do comprovativo..."
        setTextColor(white)
        setHintTextColor(lightBlue)
        textSize = 13f
        minLines = 5
        gravity = Gravity.TOP
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = roundRect(bgTop, borderBlue, 12)
        inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE
    }

    manual.addView(
        txt("Operadora", 12f, lightBlue)
    )
    manual.addView(operadora)

    manual.addView(
        txt("Valor (MT)", 12f, lightBlue).apply {
            setPadding(0, dp(8), 0, 0)
        }
    )
    manual.addView(valor)

    manual.addView(
        txt("Remetente", 12f, lightBlue).apply {
            setPadding(0, dp(8), 0, 0)
        }
    )
    manual.addView(remetente)

    manual.addView(
        txt("Texto do comprovativo", 12f, lightBlue).apply {
            setPadding(0, dp(8), 0, 0)
        }
    )
    manual.addView(comprovativo)

    val registar = TextView(this).apply {
        text = "REGISTAR COMPROVATIVO"
        textSize = 14f
        setTextColor(white)
        setTypeface(null, Typeface.BOLD)
        gravity = Gravity.CENTER
        setPadding(0, dp(16), 0, dp(16))
        background = roundRect(red, red, 14)

        setOnClickListener {

            val texto = comprovativo.text.toString().trim()
            val nomeOperadora = operadora.text.toString().trim()
            val montante = valor.text.toString().trim()
            val pessoa = remetente.text.toString().trim()

            if (
                texto.isBlank() ||
                nomeOperadora.isBlank() ||
                montante.isBlank()
            ) {
                Toast.makeText(
                    this@MainActivity,
                    "Preenche a operadora, o valor e o comprovativo.",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }

            val historico = prefs.getString(
                "pag_historico",
                ""
            ) ?: ""

            val textoSeguro = android.util.Base64.encodeToString(
                texto.toByteArray(Charsets.UTF_8),
                android.util.Base64.NO_WRAP
            )

            val pessoaSegura = android.util.Base64.encodeToString(
                pessoa.toByteArray(Charsets.UTF_8),
                android.util.Base64.NO_WRAP
            )

            val novo = listOf(
                System.currentTimeMillis().toString(),
                nomeOperadora,
                montante,
                pessoaSegura,
                textoSeguro,
                "PENDENTE"
            ).joinToString("|")

            val atualizado = if (historico.isBlank()) {
                novo
            } else {
                "$novo\n$historico"
            }

            prefs.edit()
                .putString("pag_historico", atualizado)
                .remove("pag_manual_operadora")
                .remove("pag_manual_valor")
                .remove("pag_manual_remetente")
                .apply()

            Toast.makeText(
                this@MainActivity,
                "Comprovativo registado como pendente.",
                Toast.LENGTH_LONG
            ).show()

            navegarPara("Pagamentos")
        }
    }

    manual.addView(registar)
    content.addView(manual)


    // ============================================================
    // 5. HISTÓRICO DE RECEBIMENTOS
    // ============================================================

    val historicoCard = novaSecao(
        "▤  HISTÓRICO DE RECEBIMENTOS",
        "Pesquisa, filtra e administra os comprovativos."
    )

    var filtroAtual = "Todos"

    val historicoLista = prefs.getString(
        "pag_historico",
        ""
    ) ?: ""

    val registos = historicoLista.lines()
        .filter { it.isNotBlank() }
        .toMutableList()

    val totalTexto = txt("Comprovativos: 0", 13f, white, true)
    val confirmadoTexto = txt("Total confirmado: 0 MT", 13f, green, true)
    val mpesaTexto = txt("M-Pesa: 0 MT", 12f, Color.rgb(255, 100, 110), true)
    val emolaTexto = txt("E-Mola: 0 MT", 12f, Color.rgb(255, 170, 80), true)

    historicoCard.addView(totalTexto)
    historicoCard.addView(confirmadoTexto)
    historicoCard.addView(mpesaTexto)
    historicoCard.addView(emolaTexto)

    // PESQUISA
    val pesquisa = EditText(this).apply {
        hint = "Pesquisar nome, número ou referência..."
        setTextColor(white)
        setHintTextColor(lightBlue)
        textSize = 13f
        isSingleLine = true
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = roundRect(bgTop, borderBlue, 12)
    }

    var atualizarHistorico: (() -> Unit)? = null

    val listaHistorico = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    // FILTROS
    val filtros = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun adicionarFiltro(nome: String) {
        filtros.addView(
            smallActionBtn(nome, cyan) {
                filtroAtual = nome
                atualizarHistorico?.invoke()
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
    }

    adicionarFiltro("Todos")
    adicionarFiltro("M-Pesa")
    adicionarFiltro("E-Mola")

    historicoCard.addView(
        txt("Filtrar comprovativos", 12f, lightBlue).apply {
            setPadding(0, dp(12), 0, dp(5))
        }
    )

    historicoCard.addView(filtros)

    historicoCard.addView(
        txt("Pesquisar", 12f, lightBlue).apply {
            setPadding(0, dp(12), 0, dp(5))
        }
    )

    historicoCard.addView(pesquisa)
    historicoCard.addView(listaHistorico)

    // LIMPAR HISTÓRICO
    val limparHistorico = smallActionBtn("Limpar histórico", red) {

        android.app.AlertDialog.Builder(this@MainActivity)
            .setTitle("Limpar histórico?")
            .setMessage(
                "Todos os comprovativos serão eliminados. " +
                "Esta ação não pode ser desfeita."
            )
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Limpar") { _, _ ->

                registos.clear()

                prefs.edit()
                    .putString("pag_historico", "")
                    .apply()

                Toast.makeText(
                    this@MainActivity,
                    "Histórico limpo.",
                    Toast.LENGTH_SHORT
                ).show()

                atualizarHistorico?.invoke()
            }
            .show()
    }

    historicoCard.addView(
        limparHistorico,
        LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(12)
        }
    )

    // ============================================================
    // FUNÇÕES DE LEITURA DOS COMPROVATIVOS
    // ============================================================

    fun decodificarPagamento(texto: String): String {
        return try {
            String(
                android.util.Base64.decode(
                    texto,
                    android.util.Base64.DEFAULT
                ),
                Charsets.UTF_8
            )
        } catch (e: Exception) {
            ""
        }
    }

    fun eMpesa(nome: String): Boolean {
        val n = nome.lowercase()
        return n.contains("mpesa") || n.contains("m-pesa")
    }

    fun eEmola(nome: String): Boolean {
        val n = nome.lowercase()
        return n.contains("e-mola") || n.contains("emola")
    }

    fun estadoConfirmado(estado: String): Boolean {
        return estado.uppercase() in listOf(
            "CONFIRMADO",
            "CONFIRMADA",
            "RECEBIDO",
            "VERIFICADO",
            "PAGO"
        )
    }

    // Recuperar número de destino do SMS
    fun extrairNumeroDestino(
        operadora: String,
        sms: String
    ): String {

        if (sms.isBlank()) return ""

        if (eMpesa(operadora)) {

            val numero = Regex(
                """de\s+(?:258)?((?:84|85)\d{7})"""
            ).find(sms)?.groupValues?.getOrNull(1)

            return numero ?: ""
        }

        if (eEmola(operadora)) {

            val conteudo = Regex(
                """Conte[uú]do\s*:\s*(.*?)(?:\.?\s*(?:O seu novo saldo|Em caso de duvida|$))""",
                RegexOption.IGNORE_CASE
            ).find(sms)?.groupValues?.getOrNull(1) ?: ""

            val candidatos = Regex(
                """(?:258)?(?:84|85)\d{7}"""
            ).findAll(conteudo)
                .mapNotNull { resultado ->

                    val digitos = resultado.value.filter { it.isDigit() }

                    when {
                        digitos.length == 12 &&
                            digitos.startsWith("258") ->
                            digitos.removePrefix("258")

                        digitos.length == 9 -> digitos

                        else -> null
                    }
                }
                .distinct()
                .toList()

            return if (candidatos.size == 1) {
                candidatos.first()
            } else {
                ""
            }
        }

        return ""
    }

    // Recuperar referência do SMS
    fun extrairReferencia(sms: String): String {

        if (sms.isBlank()) return ""

        val mpesa = Regex(
            """Confirmado\s+([A-Z0-9]+)\.""",
            RegexOption.IGNORE_CASE
        ).find(sms)?.groupValues?.getOrNull(1)

        if (!mpesa.isNullOrBlank()) return mpesa

        val emola = Regex(
            """ID\s+Trans:\s*([A-Z0-9.]+)""",
            RegexOption.IGNORE_CASE
        ).find(sms)?.groupValues?.getOrNull(1)

        return emola ?: ""
    }

    // Procurar pacote na tabela guardada
    fun procurarPacote(valor: String): Int {

        val montante = valor
            .replace(",", ".")
            .toDoubleOrNull() ?: return 0

        val tabela = prefs.getString("tabela_pacotes", "") ?: ""

        tabela.split(";").forEach { item ->

            val partes = item.split(":")

            if (partes.size == 2) {

                val preco = partes[0].toDoubleOrNull()
                val megas = partes[1].toIntOrNull()

                if (
                    preco != null &&
                    megas != null &&
                    kotlin.math.abs(preco - montante) < 0.01
                ) {
                    return megas
                }
            }
        }

        return 0
    }

    // ============================================================
    // ATUALIZAR HISTÓRICO
    // ============================================================

    atualizarHistorico = {

        listaHistorico.removeAllViews()

        var totalConfirmado = 0.0
        var totalMpesa = 0.0
        var totalEmola = 0.0

        // CALCULAR TOTAIS
        registos.forEach { registo ->

            val partes = registo.split("|")

            if (partes.size >= 6) {

                val valor = partes[2]
                    .replace(",", ".")
                    .toDoubleOrNull() ?: 0.0

                val estado = partes[5]

                if (estadoConfirmado(estado)) {

                    totalConfirmado += valor

                    if (eMpesa(partes[1])) {
                        totalMpesa += valor
                    }

                    if (eEmola(partes[1])) {
                        totalEmola += valor
                    }
                }
            }
        }

        totalTexto.text = "Comprovativos: ${registos.size}"

        confirmadoTexto.text =
            "Total confirmado: ${totalConfirmado.toInt()} MT"

        mpesaTexto.text =
            "M-Pesa: ${totalMpesa.toInt()} MT"

        emolaTexto.text =
            "E-Mola: ${totalEmola.toInt()} MT"

        val termo = pesquisa.text.toString()
            .trim()
            .lowercase()

        // PESQUISAR E FILTRAR
        val encontrados = registos.withIndex().filter { (_, registo) ->

            val partes = registo.split("|")

            if (partes.size < 6) {
                false
            } else {

                val operadora = partes[1]
                val pessoa = decodificarPagamento(partes[3])
                val comprovativo = decodificarPagamento(partes[4])

                val numero = extrairNumeroDestino(
                    operadora,
                    comprovativo
                )

                val megas = procurarPacote(partes[2])

                val referencia = extrairReferencia(comprovativo)

                val correspondeFiltro = when (filtroAtual) {
                    "M-Pesa" -> eMpesa(operadora)
                    "E-Mola" -> eEmola(operadora)
                    else -> true
                }

                val correspondePesquisa =
                    termo.isBlank() ||
                    pessoa.lowercase().contains(termo) ||
                    operadora.lowercase().contains(termo) ||
                    comprovativo.lowercase().contains(termo) ||
                    partes[2].lowercase().contains(termo) ||
                    numero.contains(termo) ||
                    megas.toString().contains(termo) ||
                    referencia.lowercase().contains(termo)

                correspondeFiltro && correspondePesquisa
            }
        }

        if (encontrados.isEmpty()) {

            listaHistorico.addView(
                txt(
                    "Nenhum comprovativo encontrado.",
                    13f,
                    lightBlue
                ).apply {
                    setPadding(0, dp(15), 0, dp(15))
                }
            )
        }

        // CRIAR CARTÕES
        encontrados.forEach { (indiceOriginal, registo) ->

            val partes = registo.split("|")

            val operadora = partes[1]
            val valor = partes[2]
            val pessoa = decodificarPagamento(partes[3])
            val comprovativo = decodificarPagamento(partes[4])
            val estado = partes[5].uppercase()

            val confirmado = estadoConfirmado(estado)
            val resolvido = estado == "RESOLVIDO"

            val numero = extrairNumeroDestino(
                operadora,
                comprovativo
            )

            val megas = procurarPacote(valor)

            val referencia = extrairReferencia(comprovativo)

            val corOperadora = when {
                eMpesa(operadora) -> red
                eEmola(operadora) -> Color.rgb(255, 155, 65)
                else -> cyan
            }

            val fundoOperadora = when {
                eMpesa(operadora) -> Color.rgb(75, 20, 28)
                eEmola(operadora) -> Color.rgb(75, 39, 14)
                else -> Color.rgb(15, 40, 70)
            }

            val corEstado = when {
                confirmado -> green
                resolvido -> cyan
                else -> yellow
            }

            val textoEstado = when {
                confirmado -> "✓ CONFIRMADO"
                resolvido -> "● RESOLVIDO"
                else -> "● PENDENTE"
            }

            val linha = cardBox(cardNavy, borderBlue)

            // ETIQUETA DA OPERADORA
            val etiqueta = TextView(this@MainActivity).apply {
                text = operadora.uppercase()
                textSize = 12f
                setTextColor(corOperadora)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(6), dp(10), dp(6))

                background = roundRect(
                    fundoOperadora,
                    corOperadora,
                    8
                )
            }

            linha.addView(
                etiqueta,
                LinearLayout.LayoutParams(-2, -2)
            )

            // VALOR
            linha.addView(
                txt(
                    "$valor MT",
                    18f,
                    white,
                    true
                ).apply {
                    setPadding(0, dp(8), 0, dp(8))
                }
            )

            // REMETENTE
            linha.addView(
                txt(
                    "Remetente: ${pessoa.ifBlank { "Não indicado" }}",
                    12f,
                    lightBlue
                )
            )

            // NÚMERO
            linha.addView(
                txt(
                    "Número: ${numero.ifBlank { "Não identificado" }}",
                    12f,
                    lightBlue
                )
            )

            // PACOTE
            linha.addView(
                txt(
                    "Pacote: ${
                        if (megas > 0) "$megas MB"
                        else "Não encontrado na tabela"
                    }",
                    12f,
                    lightBlue
                )
            )

            // REFERÊNCIA
            linha.addView(
                txt(
                    "Referência: ${referencia.ifBlank { "Não identificada" }}",
                    12f,
                    lightBlue
                )
            )

            // DATA E HORA
            val data = partes[0].toLongOrNull() ?: 0L

            val dataTexto = if (data > 0L) {

                java.text.SimpleDateFormat(
                    "dd/MM/yyyy '•' HH'h'mm",
                    java.util.Locale.getDefault()
                ).format(java.util.Date(data))

            } else {
                "Data desconhecida"
            }

            linha.addView(
                txt(
                    "Data/hora: $dataTexto",
                    11f,
                    lightBlue
                ).apply {
                    setPadding(0, dp(7), 0, dp(5))
                }
            )

            // ESTADO
            linha.addView(
                txt(
                    textoEstado,
                    12f,
                    corEstado,
                    true
                ).apply {
                    setPadding(0, dp(5), 0, dp(5))
                }
            )

            // ELIMINAR SOMENTE PENDENTES
            if (!confirmado && !resolvido) {

                linha.addView(
                    smallActionBtn("Eliminar pendente", red) {

                        android.app.AlertDialog.Builder(
                            this@MainActivity
                        )
                            .setTitle("Eliminar comprovativo?")
                            .setMessage(
                                "Este comprovativo pendente será removido."
                            )
                            .setNegativeButton("Cancelar", null)
                            .setPositiveButton("Eliminar") { _, _ ->

                                if (indiceOriginal in registos.indices) {

                                    registos.removeAt(indiceOriginal)

                                    prefs.edit()
                                        .putString(
                                            "pag_historico",
                                            registos.joinToString("\n")
                                        )
                                        .apply()

                                    atualizarHistorico?.invoke()
                                }
                            }
                            .show()
                    }
                )
            }

            listaHistorico.addView(linha)
        }
    }

    // ATUALIZAR AO PESQUISAR
    pesquisa.addTextChangedListener(
        object : android.text.TextWatcher {

            override fun beforeTextChanged(
                s: CharSequence?,
                start: Int,
                count: Int,
                after: Int
            ) {}

            override fun onTextChanged(
                s: CharSequence?,
                start: Int,
                before: Int,
                count: Int
            ) {
                atualizarHistorico?.invoke()
            }

            override fun afterTextChanged(
                s: android.text.Editable?
            ) {}
        }
    )

    atualizarHistorico?.invoke()

    content.addView(historicoCard)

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
                addView(
                    txt(
                        "Megas · ${item.hora} · ${item.simInfo}",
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
                addView(
                    pillBadge(
                        statusText,
                        corEstado,
                        fundoEstado,
                        corEstado
                    )
                )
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
        simSelecionado = preferencias.getInt("sim_selecionado", 1)
            .coerceIn(1, 2)
    }

    private fun guardarContadores() {
        preferencias.edit()
            .putInt("sim1_usados", sim1Usados)
            .putInt("sim2_usados", sim2Usados)
            .putInt("sim_selecionado", simSelecionado)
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

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            val tamanho = width.coerceAtMost(height).toFloat()
            val padding = dp(12).toFloat()
            val rect = RectF(
                padding,
                padding,
                tamanho - padding,
                tamanho - padding
            )

            canvas.drawArc(rect, 0f, 360f, false, paintFundo)
            canvas.drawArc(
                rect,
                -90f,
                360f * percentagem,
                false,
                paintProgresso
            )

            canvas.drawText(
                valorPrincipal,
                tamanho / 2f,
                tamanho / 2f + dp(2),
                paintValor
            )

            canvas.drawText(
                textoInferior,
                tamanho / 2f,
                tamanho / 2f + dp(18),
                paintTexto
            )
        }
    }

    // ============================================================
    // 14. HELPERS VISUAIS E USSD
    // ============================================================

    private fun iniciarUssd(codigoUssd: String, slotSim: Int = simSelecionado) {
        if (checkSelfPermission(android.Manifest.permission.CALL_PHONE)
            != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.CALL_PHONE), 101)
            return
        }

        val uri = android.net.Uri.parse("tel:" + android.net.Uri.encode(codigoUssd))
        val intent = Intent(Intent.ACTION_CALL, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val simIndex = (slotSim - 1).coerceAtLeast(0)
            putExtra("com.android.phone.extra.slot", simIndex)
            putExtra("simSlot", simIndex)
            putExtra("slot", simIndex)
            putExtra("subscription", simIndex)
        }
        startActivity(intent)
    }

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
                View(this@MainActivity).apply {
                    setBackgroundColor(borderBlue)
                },
                LinearLayout.LayoutParams(dp(2), dp(14)).apply {
                    rightMargin = dp(8)
                }
            )

            addView(
                txt(titulo, 11f, lightBlue, true),
                LinearLayout.LayoutParams(0, -2, 1f)
            )

            val badge = txt("$quantidade", 11f, white, true).apply {
                gravity = Gravity.CENTER
                background = oval(cardDark, borderBlue)
            }
            addView(
                badge,
                LinearLayout.LayoutParams(dp(26), dp(26)).apply {
                    rightMargin = dp(8)
                }
            )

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
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(10)
            }
            background = roundRect(corFundo, corBorda, 14)
        }
    }

    private fun smallActionBtn(
        texto: String,
        cor: Int,
        acao: () -> Unit
    ): TextView {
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

    private fun pillBadge(
        texto: String,
        corTexto: Int,
        corFundo: Int,
        corBorda: Int
    ): TextView {
        return TextView(this).apply {
            this.text = texto
            textSize = 10f
            setTextColor(corTexto)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = roundRect(corFundo, corBorda, 20)
        }
    }

    private fun roundRect(
        corFundo: Int,
        corBorda: Int,
        raioDp: Int
    ): GradientDrawable {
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

    private fun txt(
        texto: String,
        tamanho: Float,
        cor: Int,
        negrito: Boolean = false
    ): TextView {
        return TextView(this).apply {
            text = texto
            textSize = tamanho
            setTextColor(cor)
            if (negrito) setTypeface(null, Typeface.BOLD)
        }
    }
}
