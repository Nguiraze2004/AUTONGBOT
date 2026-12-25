package com.nguiraze.net

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.Normalizer

class UssdAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "NGUIRAZE_USSD"
        private const val TEMPO_LIMITE_LEITURA_MS = 10000L

        const val EXTRA_PEDIDO_ID = "extra_pedido_id"
        const val EXTRA_ESTADO_USSD = "extra_estado_ussd"
    }

    // ============================================================
    // PREFERÊNCIAS
    // ============================================================

    private val velocidadePrefs by lazy {
        getSharedPreferences("nguiraze_ussd_config", MODE_PRIVATE)
    }

    private val preferencias by lazy {
        getSharedPreferences("ussd_debug", MODE_PRIVATE)
    }

    private val pedidoPrefs by lazy {
        getSharedPreferences("ussd_pedido_ativo", MODE_PRIVATE)
    }

    // ============================================================
    // SESSÃO INDEPENDENTE DE CONSULTAS DOS SIMs
    // ============================================================

    private val consultaSimPrefs by lazy {
    getSharedPreferences("nguiraze_sim_consultas", MODE_PRIVATE)
    
    }

    // ============================================================
    // CONFIGURAÇÃO DE VELOCIDADE USSD
    // ============================================================

    private fun intervaloLeitura(): Long {
    return 20L
    }
    
    private fun atrasoEnviar(): Long {
    return when (
        velocidadePrefs.getString("modo_velocidade_ussd", "automatico")
    ) {
        "seguro" -> 900L
        "rapido" -> 0L
        "ultra" -> 100L
        else -> 750L
    }
}

private fun atrasoEnviarPorEtapa(passo: Int): Long {
    return when (
        velocidadePrefs.getString("modo_velocidade_ussd", "automatico")
    ) {
        "seguro" -> 900L
        "rapido" -> 0L
        "ultra" -> 100L
        else -> when (passo) {
            1 -> 900L
            2 -> 650L
            3 -> 450L
            4 -> 350L
            else -> 500L
        }
    }
}

private fun maxTentativas(): Int {
    return (TEMPO_LIMITE_LEITURA_MS / intervaloLeitura())
        .toInt().coerceAtLeast(1)
}

    // ============================================================
    // OUTROS RECURSOS
    // ============================================================

    private val clipboard by lazy {
        getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
    }

    private val handler = Handler(Looper.getMainLooper())


    // 1 = Serviços de Internet -> 7
    // 2 = Transferir megas -> 2
    // 3 = Número do recipiente
    // 4 = Quantidade de MB
    // 5 = Aguardar resultado final

    private var passoAtual = 1
    private var ultimoTimestampVisto = 0L
    private var ultimoIdVisto = ""

    private var tentativasLeitura = 0
    private var pacoteUltimaJanela = ""

    private var ultimoEnvioMs = 0L
    private var ultimoCliqueSimMs = 0L
    private var ultimoLogSimMs = 0L

    private var envioEmAndamento = false
    private var respostaTentadaNoPasso = false
    private var resultadoJaTratado = false
    private var verificacaoAtiva = false
    // Estado independente das consultas dos SIMs
    private var consultaSimAtiva = false
    private var consultaSimPasso = 0
    private var consultaSimTentativas = 0
    private var consultaSimId = ""
    private var consultaSimPollingIniciado = false
    private var consultaSimEnvioEmAndamento = false

    // ============================================================
    // LEITURA REPETIDA DA JANELA USSD
    // ============================================================

    private val repetirLeituraRunnable = object : Runnable {
    override fun run() {
        if (!verificacaoAtiva) return

        if (!pedidoPrefs.getBoolean("ativo", false)) {
            cancelarTimers()
            return
        }

        val idAtual = pedidoPrefs.getString("id", "") ?: ""
        val timestamp = pedidoPrefs.getLong("timestamp", 0L)
        val agora = System.currentTimeMillis()

        val sessaoValida =
            idAtual.isNotBlank() &&
            timestamp > 0L &&
            agora - timestamp in 0..90_000L

        if (!sessaoValida) {
            cancelarTimers()

            if (idAtual.isNotBlank()) {
                encerrarExecucao(
                    "SESSAO_EXPIRADA",
                    idAtual,
                    "ENCERRADO_TIMEOUT"
                )
            }
            return
        }

        tentativasLeitura++

        val raiz = rootInActiveWindow

        if (raiz != null) {
            val textos = mutableListOf<String>()
            analisarElementos(raiz, 0, textos)

            val leitura = textos.distinct()
                .joinToString("\n")
                .trim()

            if (leitura.isNotBlank()) {
                val pacote = raiz.packageName?.toString() ?: pacoteUltimaJanela

                if (ehJanelaSistemaOuTelefone(pacote, leitura)) {
                    pacoteUltimaJanela = pacote
                    processarJanela(raiz, pacote, leitura)
                }
            }
        }

        if (!verificacaoAtiva) return

        if (tentativasLeitura >= maxTentativas()) {
            verificacaoAtiva = false
            finalizarPorTimeout()
            return
        }

        handler.postDelayed(this, intervaloLeitura())
    }
}


   private val repetirConsultaSimRunnable = object : Runnable {
    override fun run() {
        if (
            !consultaSimAtiva ||
            !consultaSimPrefs.getBoolean("ativo", false)
        ) {
            consultaSimAtiva = false
            consultaSimPollingIniciado = false
            return
        }

        if (consultaSimTentativas >= maxTentativas()) {
            consultaSimAtiva = false
            consultaSimPollingIniciado = false

            consultaSimPrefs.edit()
                .putBoolean("ativo", false)
                .putString("estado", "TIMEOUT")
                .apply()

            Log.w(TAG, "Consulta do SIM terminou por timeout.")
            return
        }

        consultaSimTentativas++

        val raiz = rootInActiveWindow

        if (raiz != null) {
            val textos = mutableListOf<String>()
            analisarElementos(raiz, 0, textos)

            val leitura = textos.distinct()
                .joinToString("\n")
                .trim()

            if (leitura.isNotBlank()) {
                processarConsultaSim(raiz, leitura)
            }
        }

        if (
            consultaSimAtiva &&
            consultaSimPrefs.getBoolean("ativo", false) &&
            consultaSimTentativas < maxTentativas()
        ) {
            handler.postDelayed(
                this,
                intervaloLeitura()
            )
        } else if (consultaSimTentativas >= maxTentativas()) {
            consultaSimAtiva = false
            consultaSimPollingIniciado = false

            consultaSimPrefs.edit()
                .putBoolean("ativo", false)
                .putString("estado", "TIMEOUT")
                .apply()

            Log.w(TAG, "Consulta do SIM terminou por timeout.")
        }
    }
}

    // ============================================================
    // INICIAR LEITURA INDEPENDENTE DOS SIMs
    // ============================================================

private fun iniciarTentativasConsultaSim() {
    if (consultaSimPollingIniciado) return

    consultaSimPollingIniciado = true

    handler.removeCallbacks(repetirConsultaSimRunnable)

    consultaSimTentativas = 0
    consultaSimAtiva = true

    handler.postDelayed(
        repetirConsultaSimRunnable,
        intervaloLeitura()
    )
}

    // ============================================================
    // IDENTIFICAR NOVO PEDIDO
    // ============================================================

    private fun sincronizarNovoPedidoSeNecessario(
        idPedido: String,
        tsPedido: Long
    ) {
        val mudouId =
            idPedido.isNotBlank() && idPedido != ultimoIdVisto

        val mudouTs =
            tsPedido > 0L && tsPedido != ultimoTimestampVisto

        if (mudouId || mudouTs) {
            Log.i(TAG, "Nova sessão USSD identificada: $idPedido")

            ultimoIdVisto = idPedido
            ultimoTimestampVisto = tsPedido

            passoAtual = 1
            tentativasLeitura = 0
            ultimoEnvioMs = 0L
            envioEmAndamento = false
            respostaTentadaNoPasso = false
            resultadoJaTratado = false

            cancelarTimers()
        }
    }

    // ============================================================
    // EVENTOS DE ACESSIBILIDADE
    // ============================================================

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val pacote = event.packageName?.toString() ?: "Desconhecida"

        if (pacote == applicationContext.packageName) return

        val raiz = rootInActiveWindow ?: return

        val textos = mutableListOf<String>()

        event.text?.forEach {
            val s = it?.toString()?.trim().orEmpty()
            if (s.isNotEmpty()) textos.add(s)
        }

        analisarElementos(raiz, 0, textos)

        val leitura = textos.distinct()
            .joinToString("\n")
            .trim()

        if (leitura.isBlank()) return
        
 // ============================================================
 // RECUPERAR SESSÃO DE CONSULTA DOS SIMs
 // ============================================================
  val novoIdConsulta =
    consultaSimPrefs.getString("id", "") ?: ""

if (
    consultaSimPrefs.getBoolean("ativo", false) &&
    (
        !consultaSimAtiva ||
        consultaSimId != novoIdConsulta
    )
) {
    consultaSimAtiva = true
    consultaSimTentativas = 0

    consultaSimId =
        consultaSimPrefs.getString("id", "") ?: ""

    consultaSimPasso =
        consultaSimPrefs.getInt("passo", 0)

    consultaSimEnvioEmAndamento = false
    consultaSimPollingIniciado = false

    handler.removeCallbacks(repetirConsultaSimRunnable)

    Log.d(
        TAG,
        "Sessão de consulta recuperada: $consultaSimId | passo=$consultaSimPasso"
    )
}
        // ============================================================
        // VERIFICAR CONSULTA INDEPENDENTE DOS SIMs
        // ============================================================

        if (consultaSimAtiva) {
            pacoteUltimaJanela = pacote

            if (ehDialogoEscolhaSim(leitura)) {
                val simDesejado =
                    consultaSimPrefs.getInt("sim", 1).coerceIn(1, 2)

                if (selecionarCartaoSim(raiz, simDesejado)) {
                    Log.d(TAG, "SIM $simDesejado selecionado para consulta.")
                    iniciarTentativasConsultaSim()
                }

                return
            }

            if (!ehJanelaSistemaOuTelefone(pacote, leitura)) return

iniciarTentativasConsultaSim()
processarConsultaSim(raiz, leitura)
return
        }

        val agora = System.currentTimeMillis()

        val pedidoAtivo =
            pedidoPrefs.getBoolean("ativo", false)

        val idPedidoAtivo =
            pedidoPrefs.getString("id", "") ?: ""

        val timestampPedido =
            pedidoPrefs.getLong("timestamp", 0L)

        val sessaoValida =
            pedidoAtivo &&
                idPedidoAtivo.isNotBlank() &&
                timestampPedido > 0L &&
                (agora - timestampPedido in 0..90_000L)

        preferencias.edit()
            .putString("ultima_leitura", leitura)
            .putString("ultima_janela", pacote)
            .putBoolean("sessao_ativa", sessaoValida)
            .apply()

        Log.d(
            TAG,
            "[$pacote | id=$idPedidoAtivo | passo=$passoAtual | ativo=$sessaoValida]\n$leitura"
        )

        if (!sessaoValida) {
            cancelarTimers()

            if (pedidoAtivo && idPedidoAtivo.isNotBlank()) {
                encerrarExecucao(
                    "SESSAO_EXPIRADA",
                    idPedidoAtivo,
                    "ENCERRADO_TIMEOUT"
                )
            }

            return
        }

        sincronizarNovoPedidoSeNecessario(
            idPedidoAtivo,
            timestampPedido
        )

        pacoteUltimaJanela = pacote

        val janelaSimOuMarcador =
            ehDialogoEscolhaSim(leitura) ||
                ehTelaMarcadorOuChamada(pacote, leitura)

        if (
            janelaSimOuMarcador &&
            agora - ultimoLogSimMs > 1500L
        ) {
            ultimoLogSimMs = agora
            registarDiagnosticoBotoesSim(raiz, 0)
        }

        if (ehDialogoEscolhaSim(leitura)) {
            if (agora - ultimoCliqueSimMs < 1200L) return

            val simDesejado =
                pedidoPrefs.getInt("sim", 1).coerceIn(1, 2)

            if (selecionarCartaoSim(raiz, simDesejado)) {
                ultimoCliqueSimMs = agora
                passoAtual = 1
                tentativasLeitura = 0
                respostaTentadaNoPasso = false

                iniciarTentativas()

                Log.d(
                    TAG,
                    "SIM $simDesejado selecionado para id=$idPedidoAtivo"
                )
            }

            return
        }

        if (!ehJanelaSistemaOuTelefone(pacote, leitura)) {
            return
        }

        processarJanela(raiz, pacote, leitura)
    }

    // ============================================================
    // DIAGNÓSTICO DOS BOTÕES SIM
    // ============================================================

    private fun registarDiagnosticoBotoesSim(
        node: AccessibilityNodeInfo,
        nivel: Int = 0
    ) {
        if (nivel > 9) return

        val texto = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()

        val viewId =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2) {
                node.viewIdResourceName.orEmpty()
            } else {
                ""
            }

        val classe = node.className?.toString().orEmpty()

        val rect = Rect()
        node.getBoundsInScreen(rect)

        val temPista =
            texto.isNotEmpty() ||
                desc.isNotEmpty() ||
                viewId.contains("sim", ignoreCase = true) ||
                viewId.contains("slot", ignoreCase = true) ||
                viewId.contains("call", ignoreCase = true) ||
                classe.contains("ImageButton", ignoreCase = true) ||
                classe.contains("Button", ignoreCase = true)

        if (temPista && node.isEnabled) {
            Log.d(
                TAG,
                "SIM_INSPECT [n=$nivel | click=${node.isClickable} | id=$viewId | cls=$classe | txt='$texto' | desc='$desc' | rect=$rect]"
            )
        }

        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue
            registarDiagnosticoBotoesSim(filho, nivel + 1)
        }
    }

    // ============================================================
    // PROCESSAR JANELA USSD
    // ============================================================

    private fun limparPrefixo258(num: String): String {
        val d = num.filter { it.isDigit() }
        return if (d.length == 12 && d.startsWith("258")) d.removePrefix("258") else d
    }

    private fun processarJanela(
        raiz: AccessibilityNodeInfo,
        pacote: String,
        leitura: String
    ) {
        if (!pedidoPrefs.getBoolean("ativo", false)) return
        if (envioEmAndamento) return
        if (resultadoJaTratado) return

        val idAtual =
            pedidoPrefs.getString("id", "") ?: ""

        if (idAtual.isBlank()) {
            Log.e(TAG, "Pedido sem ID. A ignorar leitura USSD.")
            return
        }

        val agora = System.currentTimeMillis()
        val normalizada = normalizarTexto(leitura)

        val temOk = temBotaoOk(raiz, 0)
        val temCampoEditavel = encontrarCampoEditavel(raiz, 0) != null

        val numeroPedido =
            (pedidoPrefs.getString("numero", "") ?: "")
                .filter { it.isDigit() }

        val megasPedido =
            pedidoPrefs.getInt("megas", 0)

        val padraoSucesso = Regex(
            """transferiste com sucesso\s+(\d+)\s*mb[\s\S]*?para o numero\s+(\d{9,15})"""
        )

        val confirmacaoSucesso =
            padraoSucesso.find(normalizada)

        val megasConfirmados =
            confirmacaoSucesso?.groupValues
                ?.get(1)?.toIntOrNull()

        val numeroConfirmado =
            confirmacaoSucesso?.groupValues
                ?.get(2)?.filter { it.isDigit() }

        val numeroPedidoLimpo = limparPrefixo258(numeroPedido)
        val numeroConfirmadoLimpo = numeroConfirmado?.let { limparPrefixo258(it) }

        val mensagemSucesso =
            confirmacaoSucesso != null &&
                megasConfirmados == megasPedido &&
                numeroConfirmadoLimpo == numeroPedidoLimpo &&
                megasPedido > 0 &&
                numeroPedidoLimpo.isNotBlank()

        val frasesDeFalha = listOf(
            "transacao sem sucesso",
            "transacao falhou",
            "transacao falhada",
            "transferencia sem sucesso",
            "transferencia falhou",
            "transferencia falhada",
            "transferencia nao concluida",
            "transferencia nao realizada",
            "transferencia nao foi realizada",
            "transferencia nao foi possivel",
            "nao foi possivel transferir",
            "nao foi possivel concluir",
            "nao foi possivel processar",
            "nao foi possivel realizar",
            "nao foi possivel efetuar",
            "pedido nao processado",
            "pedido nao foi processado",
            "operacao falhou",
            "operacao nao concluida",
            "operacao nao foi concluida",
            "falha na transferencia",
            "erro ao transferir",
            "erro ao efetuar transferencia",
            "saldo insuficiente",
            "saldo indisponivel",
            "nao tens saldo suficiente",
            "nao tem saldo suficiente",
            "problema de ligacao",
            "codigo mmi invalido",
            "connection problem",
            "invalid mmi code",
            "numero do destinatario invalido",
            "destinatario invalido",
            "servico indisponivel",
            "servico temporariamente indisponivel",
            "limite diario atingido",
            "limite excedido",
            "atingiste o limite diario de 10 transferencias de megas",
            "atingiste o limite diario",
            "tenta novamente amanha",
            "limite diario de 10 transferencias",
        )

        val mensagemFalha =
            frasesDeFalha.any { normalizada.contains(it) } ||
                (
                    normalizada.contains("msisdn") &&
                        normalizada.contains("is invalid")
                    )

        val pareceConfirmacao =
            normalizada.contains("deseja confirmar") ||
                normalizada.contains("pretende confirmar") ||
                normalizada.contains("confirma a transferencia") ||
                normalizada.contains("confirmar transferencia") ||
                normalizada.contains("confirme a transferencia") ||
                normalizada.contains("para confirmar")

        val emProcessamento =
            normalizada.contains("ussd code running") ||
                normalizada.contains("a processar") ||
                normalizada.contains("aguarde")

        val resultadoFinal =
            mensagemSucesso ||
                mensagemFalha ||
                (passoAtual >= 5 && temOk && !temCampoEditavel && !pareceConfirmacao && !emProcessamento)

        if (resultadoFinal) {
            resultadoJaTratado = true
            cancelarTimers()

            val clicouOk = clicarBotaoOk(raiz, 0)

            if (mensagemSucesso) {
                val megas = megasConfirmados ?: megasPedido
                val numero = numeroConfirmadoLimpo ?: numeroPedidoLimpo
                val assinatura = "$numero-$megas"

                preferencias.edit()
                    .putString("ultimo_id_ussd", idAtual)
                    .putString("ultima_assinatura", assinatura)
                    .putLong("hora_ultima_assinatura", agora)
                    .putString(
                        "ultimo_resultado",
                        "CONCLUIDO: $megas MB para $numero"
                    )
                    .putString("ultimo_estado_ussd", "CONCLUIDO")
                    .putString(
                        "ultimo_erro_ussd",
                        if (clicouOk) {
                            "Sucesso confirmado e OK acionado"
                        } else {
                            "Sucesso confirmado (OK não necessário ou ausente)"
                        }
                    )
                    .commit()

                encerrarExecucao(
                    "CONCLUIDO",
                    idAtual,
                    "CONCLUIDO"
                )
            } else {
                val estadoFinal = if (mensagemFalha) "FALHOU" else "INCERTO"

                preferencias.edit()
                    .putString("ultimo_id_ussd", idAtual)
                    .putString(
                        "ultimo_resultado",
                        "NAO_CONCLUIDO: $normalizada"
                    )
                    .putString("ultimo_estado_ussd", estadoFinal)
                    .putString(
                        "ultimo_erro_ussd",
                        if (clicouOk) {
                            "Resultado sem confirmação de sucesso. OK acionado."
                        } else {
                            "Resultado sem confirmação de sucesso. OK não encontrado."
                        }
                    )
                    .commit()

    val limiteDiarioOperadora =
    normalizada.contains("atingiste o limite diario") &&
    normalizada.contains("transferencias de megas") &&
    normalizada.contains("tenta novamente amanha")

encerrarExecucao(
    if (mensagemFalha) "FALHOU" else "RESULTADO_INCERTO",
    idAtual,
    estadoFinal,
    limiteDiarioOperadora
)
                
            }

            return
        }

        // Se estiver a confirmar ou a processar, não enviar outra resposta.
        if (pareceConfirmacao || emProcessamento) {
            if (!verificacaoAtiva) iniciarTentativas()
            return
        }

        if (respostaTentadaNoPasso) return
        if (agora - ultimoEnvioMs < 700L) return

        val numero =
            (pedidoPrefs.getString("numero", "") ?: "").trim()

        val megas =
            pedidoPrefs.getInt("megas", 0)

    // Capturar o saldo apresentado pela operadora no passo 3
      val saldoCapturado = Regex(
    """saldo\s+de\s+dados\s*:\s*(\d+)\s*mb""",
    RegexOption.IGNORE_CASE
    ).find(normalizada)
    ?.groupValues
    ?.get(1)
    ?.toIntOrNull()

if (saldoCapturado != null) {
    pedidoPrefs.edit()
        .putInt("saldo_antes", saldoCapturado)
        .apply()

    Log.i(TAG, "Saldo antes capturado: $saldoCapturado MB")
}

        val resposta = resolverPassoAtual(
            normalizada,
            numero,
            megas
        ) ?: run {
            if (!verificacaoAtiva) iniciarTentativas()
            return
        }

        preencherEAguardarEnviar(resposta)
    }

    
// ============================================================
// PROCESSAR CONSULTAS DOS SIMs
// ============================================================
    private fun processarConsultaSim(
    raiz: AccessibilityNodeInfo,
    leitura: String
) {
    if (!consultaSimAtiva) return

    val normalizada = normalizarTexto(leitura)
    val tipo = consultaSimPrefs.getString("tipo", "") ?: ""

    Log.d(
        TAG,
        "CONSULTA SIM | tipo=$tipo | passo=$consultaSimPasso | $normalizada"
    )

    // ========================================================
    // CONSULTAR NÚMERO
    // ========================================================

    if (tipo == "numero") {

        if (consultaSimPasso == 0) {
            if (normalizada.contains("servicos")) {
                enviarRespostaConsultaSim("11", 1)
                return
            }
            return
        }

        if (consultaSimPasso == 1) {
            if (normalizada.contains("meu numero") ||
                normalizada.contains("nutel")
            ) {
                enviarRespostaConsultaSim("8", 2)
                return
            }
            return
        }

        if (consultaSimPasso == 2) {
            if (normalizada.contains("consultar meu numero")) {
                enviarRespostaConsultaSim("1", 3)
                return
            }
            return
        }

        if (consultaSimPasso == 3) {

    val textoNumerico = normalizada.filter { it.isDigit() }

    val numero = Regex("""258\d{9}""")
        .find(textoNumerico)?.value

    if (numero != null) {

        val sim = consultaSimPrefs
            .getInt("sim", 1)
            .coerceIn(1, 2)

        val chave = if (sim == 1) {
    "sim1_numero"
} else {
    "sim2_numero"
}

val prefsDados = getSharedPreferences(
    "nguiraze_net_dados",
    MODE_PRIVATE
)

val numeroAnterior = prefsDados.getString(chave, "") ?: ""

if (numeroAnterior.isNotBlank() && numeroAnterior != numero) {

    val editor = prefsDados.edit()

    if (sim == 1) {
        editor
            .putBoolean("sim1_limite_operadora", false)
            .putInt("sim1_usados", 0)
    } else {
        editor
            .putBoolean("sim2_limite_operadora", false)
            .putInt("sim2_usados", 0)
    }

    editor.commit()

    Log.i(TAG, "Novo cartão detetado no SIM $sim. Limite reiniciado.")
}

prefsDados.edit()
    .putString(chave, numero)
    .commit()

        consultaSimPrefs.edit()
            .putString("numero", numero)
            .putString("estado", "CONCLUIDO")
            .putBoolean("ativo", false)
            .apply()

        consultaSimAtiva = false
        consultaSimPollingIniciado = false

        handler.removeCallbacks(repetirConsultaSimRunnable)

        clicarBotaoOk(raiz, 0)

        Log.i(TAG, "Número do SIM $sim guardado: $numero")
    }
        }

        return
    }

    // ========================================================
    // CONSULTAR MB
    // ========================================================

    if (tipo == "megas") {

        val resultado = Regex(
            """internet\s*:\s*(\d+)\s*mb\b""",
            RegexOption.IGNORE_CASE
        ).find(leitura)

        val mb = resultado?.groupValues?.get(1)?.toIntOrNull()

        if (mb != null) {
            val gb = mb / 1024.0
            val sim = consultaSimPrefs.getInt("sim", 1)

            consultaSimPrefs.edit()
                .putInt("mb_sim_$sim", mb)
                .putFloat("gb_sim_$sim", gb.toFloat())
                .putString("estado", "CONCLUIDO")
                .putBoolean("ativo", false)
                .apply()

            consultaSimAtiva = false
            consultaSimPollingIniciado = false

            handler.removeCallbacks(repetirConsultaSimRunnable)

            clicarBotaoOk(raiz, 0)

            Log.i(
                TAG,
                "SIM $sim: Internet capturada: $mb MB (${String.format("%.2f", gb)} GB)"
            )
        }
    }
}



    // ============================================================
    // RESOLVER PASSO USSD
    // ============================================================

    private fun resolverPassoAtual(
        textoNormalizado: String,
        numeroCliente: String,
        megas: Int
    ): String? {
        return when {
            textoNormalizado.contains("saldo de dados") ||
                textoNormalizado.contains("quantos megas pretendes transferir") ||
                textoNormalizado.contains("quantidade de megas") ||
                textoNormalizado.contains("quantidade de mb") -> {
                if (megas > 0) megas.toString() else null
            }

            textoNormalizado.contains("numero do recipiente") ||
                textoNormalizado.contains("numero do destinatario") ||
                textoNormalizado.contains("digite o numero") -> {
                if (numeroCliente.isNotBlank()) numeroCliente else null
            }

            passoAtual == 1 && (
                textoNormalizado.contains("servicos de internet") ||
                    textoNormalizado.contains("servico de internet")
                ) -> "7"

            textoNormalizado.contains("transferir megas") -> "2"

            else -> null
        }
    }

    // ============================================================
    // PREENCHER CAMPO
    // ============================================================

    private fun preencherCampoTexto(
        campo: AccessibilityNodeInfo,
        texto: String
    ): Boolean {
        campo.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        campo.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                texto
            )
        }

        if (
            campo.performAction(
                AccessibilityNodeInfo.ACTION_SET_TEXT,
                args
            )
        ) {
            return true
        }

        val cm = clipboard ?: return false

        cm.setPrimaryClip(
            ClipData.newPlainText("ussd_input", texto)
        )

        return campo.performAction(
            AccessibilityNodeInfo.ACTION_PASTE
        )
    }

    // ============================================================
    // PREENCHER E ENVIAR
    // ============================================================

    private fun preencherEAguardarEnviar(texto: String) {
        val raizAtual = rootInActiveWindow ?: return
        val campo = encontrarCampoEditavel(raizAtual, 0)

        if (campo == null) {
            preferencias.edit()
                .putString(
                    "ultimo_erro_ussd",
                    "Campo editável não encontrado"
                )
                .apply()

            if (!verificacaoAtiva) iniciarTentativas()
            return
        }

        envioEmAndamento = true
        respostaTentadaNoPasso = true
        cancelarTimers()

        val passoDoEnvio = passoAtual
        val idNoEnvio =
            pedidoPrefs.getString("id", "") ?: ""

        val preencheu = preencherCampoTexto(campo, texto)

        if (!preencheu) {
            envioEmAndamento = false
            respostaTentadaNoPasso = false

            preferencias.edit()
                .putString(
                    "ultimo_erro_ussd",
                    "Falha ao preencher campo: $texto"
                )
                .apply()

            iniciarTentativas()
            return
        }

        handler.postDelayed({
            try {
                if (!pedidoPrefs.getBoolean("ativo", false)) {
                    return@postDelayed
                }

                if (
                    (pedidoPrefs.getString("id", "") ?: "") !=
                    idNoEnvio
                ) {
                    return@postDelayed
                }

                if (passoAtual != passoDoEnvio) {
                    return@postDelayed
                }

                val janela = rootInActiveWindow

                if (janela == null) {
                    respostaTentadaNoPasso = false
                    iniciarTentativas()
                    return@postDelayed
                }

                val clicou = clicarBotaoEnvio(janela, 0)

                if (clicou) {
                    ultimoEnvioMs = System.currentTimeMillis()

                    passoAtual = when (passoDoEnvio) {
                        1 -> 2
                        2 -> 3
                        3 -> 4
                        4 -> 5
                        else -> 5
                    }

                    preferencias.edit()
                        .putString(
                            "ultimo_erro_ussd",
                            "Enviado: $texto"
                        )
                        .apply()

                    Log.d(
                        TAG,
                        "Resposta enviada ($idNoEnvio): $texto | próximo passo=$passoAtual"
                    )

                    respostaTentadaNoPasso = false
                    iniciarTentativas()

                } else {
                    preferencias.edit()
                        .putString(
                            "ultimo_erro_ussd",
                            "Botão Enviar não encontrado: $texto"
                        )
                        .apply()

                    respostaTentadaNoPasso = false
                    iniciarTentativas()
                }

            } finally {
                envioEmAndamento = false
            }

        }, atrasoEnviarPorEtapa(passoDoEnvio))
    }

// ============================================================
// ENVIAR RESPOSTA DAS CONSULTAS DOS SIMs
// ============================================================

    private fun enviarRespostaConsultaSim(
    texto: String,
    proximoPasso: Int
) {
    if (consultaSimEnvioEmAndamento) return
    if (!consultaSimAtiva) return

    consultaSimEnvioEmAndamento = true

    val idEnvio = consultaSimId

    val raiz = rootInActiveWindow
    if (raiz == null) {
        consultaSimEnvioEmAndamento = false
        return
    }

    val campo = encontrarCampoEditavel(raiz, 0)

    if (campo == null) {
        consultaSimEnvioEmAndamento = false
        Log.w(TAG, "Campo USSD não encontrado para resposta: $texto")
        return
    }

    if (!preencherCampoTexto(campo, texto)) {
        consultaSimEnvioEmAndamento = false
        Log.w(TAG, "Falha ao preencher resposta USSD: $texto")
        return
    }

    handler.postDelayed({
        try {
            if (!consultaSimAtiva) return@postDelayed

            if (consultaSimId != idEnvio) return@postDelayed

            if (
                !consultaSimPrefs.getBoolean("ativo", false) ||
                (consultaSimPrefs.getString("id", "") ?: "") != idEnvio
            ) {
                return@postDelayed
            }

            val janela = rootInActiveWindow ?: return@postDelayed

            if (clicarBotaoEnvio(janela, 0)) {
                consultaSimPasso = proximoPasso

                consultaSimPrefs.edit()
                    .putInt("passo", proximoPasso)
                    .apply()

                Log.i(
                    TAG,
                    "Consulta SIM: resposta $texto enviada. Próximo passo=$proximoPasso"
                )
            } else {
                Log.w(TAG, "Botão Enviar não encontrado para: $texto")
            }

        } finally {
            consultaSimEnvioEmAndamento = false
        }
    }, atrasoEnviarPorEtapa(proximoPasso))
}

    // ============================================================
    // TENTATIVAS
    // ============================================================

    private fun iniciarTentativas() {
        handler.removeCallbacks(repetirLeituraRunnable)

        tentativasLeitura = 0
        verificacaoAtiva = true

        handler.postDelayed(
            repetirLeituraRunnable,
            intervaloLeitura()
        )
    }

    private fun cancelarTimers() {
        handler.removeCallbacks(repetirLeituraRunnable)
        verificacaoAtiva = false
        tentativasLeitura = 0
    }

    // ============================================================
    // TIMEOUT
    // ============================================================

    private fun finalizarPorTimeout() {
        if (!pedidoPrefs.getBoolean("ativo", false)) return
        if (resultadoJaTratado) return

        resultadoJaTratado = true

        val idAtual =
            pedidoPrefs.getString("id", "") ?: ""

        if (idAtual.isBlank()) {
            Log.e(TAG, "Timeout sem ID de pedido.")
            return
        }

        val estadoTimeout =
            if (passoAtual >= 5) "INCERTO" else "ENCERRADO_TIMEOUT"

        val motivo =
            if (passoAtual >= 5) {
                "Tempo esgotado sem resultado final da operadora"
            } else {
                "Tempo esgotado aguardando passo $passoAtual"
            }

        preferencias.edit()
            .putString("ultimo_id_ussd", idAtual)
            .putString("ultima_assinatura", "")
            .putString("ultimo_erro_ussd", motivo)
            .putString("ultimo_resultado", motivo)
            .putString("ultimo_estado_ussd", estadoTimeout)
            .commit()

        Log.w(TAG, "[$idAtual] $motivo")

        encerrarExecucao(
            if (passoAtual >= 5) {
                "RESULTADO_INCERTO"
            } else {
                "TIMEOUT_50_TENTATIVAS"
            },
            idAtual,
            estadoTimeout
        )
    }

    // ============================================================
    // ENCERRAR EXECUÇÃO
    // ============================================================

    private fun encerrarExecucao(
    motivo: String,
    idPedido: String,
    estadoFinal: String,
    limiteDiario: Boolean = false
) {
        cancelarTimers()

        envioEmAndamento = false
        respostaTentadaNoPasso = false
        resultadoJaTratado = false
        passoAtual = 1
        ultimoEnvioMs = 0L

        pedidoPrefs.edit()
            .putBoolean("ativo", false)
            .putString("ultimo_fim_motivo", motivo)
            .apply()

        sendBroadcast(
            Intent("com.nguiraze.net.USSD_TERMINADO")
                .setPackage(applicationContext.packageName)
                .putExtra(EXTRA_PEDIDO_ID, idPedido)
                .putExtra(EXTRA_ESTADO_USSD, estadoFinal)
                .putExtra("EXTRA_LIMITE_DIARIO_SIM", limiteDiario)
        )

        Log.d(
            TAG,
            "Execução encerrada ($idPedido): $motivo | estado=$estadoFinal"
        )
    }

    // ============================================================
    // NORMALIZAR TEXTO
    // ============================================================

    private fun normalizarTexto(entrada: String): String {
        val semAcento = Normalizer.normalize(
            entrada.lowercase(),
            Normalizer.Form.NFD
        ).replace(
            Regex("\\p{InCombiningDiacriticalMarks}+"),
            ""
        )

        return semAcento
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .trim()
    }

    // ============================================================
    // IDENTIFICAR JANELAS
    // ============================================================

    private fun ehTelaMarcadorOuChamada(
        pacote: String,
        leitura: String
    ): Boolean {
        val p = pacote.lowercase()
        val l = normalizarTexto(leitura)

        return p.contains("dialer") ||
            p.contains("incallui") ||
            p.contains("telecom") ||
            l.contains("*162#") ||
            l.contains("placa sim")
    }

    private fun ehJanelaSistemaOuTelefone(
        pacote: String,
        leitura: String
    ): Boolean {
        val p = pacote.lowercase()
        val l = normalizarTexto(leitura)

        return p.contains("phone") ||
            p.contains("dialer") ||
            p.contains("incallui") ||
            p.contains("telecom") ||
            p.contains("stk") ||
            p.contains("android") ||
            l.contains("enviar") ||
            l.contains("cancelar") ||
            l.contains("servicos de internet") ||
            l.contains("servico de internet") ||
            l.contains("transferir megas") ||
            l.contains("saldo de dados") ||
            l.contains("numero do recipiente") ||
            l.contains("quantidade de mb") ||
            l.contains("transferiste") ||
            l.contains("transacao sem sucesso")
    }

    // ============================================================
    // ESCOLHA DO SIM
    // ============================================================

    private fun ehDialogoEscolhaSim(leitura: String): Boolean {
        val t = normalizarTexto(leitura)

        return t.contains("fazer chamadas com") ||
            t.contains("escolher sim") ||
            t.contains("selecionar sim") ||
            t.contains("selecionar cartao") ||
            t.contains("usar sim") ||
            (t.contains("sim 1") && t.contains("sim 2")) ||
            (t.contains("cartao 1") && t.contains("cartao 2"))
    }

    private fun selecionarCartaoSim(
        root: AccessibilityNodeInfo,
        simDesejado: Int
    ): Boolean {
        val rotulo =
            if (simDesejado == 2) "SIM 2" else "SIM 1"

        val rotuloAlternativo =
            if (simDesejado == 2) "Cartão 2" else "Cartão 1"

        if (
            clicarPorTexto(root, rotulo, 0) ||
            clicarPorTexto(root, rotuloAlternativo, 0)
        ) {
            return true
        }

        val clicaveis = mutableListOf<AccessibilityNodeInfo>()

        coletarClicaveis(root, 0, clicaveis)

        for (item in clicaveis) {
            val texto = normalizarTexto(coletarTextoDoNo(item))

            if (texto.isBlank()) continue

            if (
                simDesejado == 1 &&
                (texto.contains("sim 1") || texto.contains("cartao 1"))
            ) {
                if (
                    item.performAction(AccessibilityNodeInfo.ACTION_CLICK) ||
                    tocarCentroDoNo(item)
                ) {
                    return true
                }
            }

            if (
                simDesejado == 2 &&
                (texto.contains("sim 2") || texto.contains("cartao 2"))
            ) {
                if (
                    item.performAction(AccessibilityNodeInfo.ACTION_CLICK) ||
                    tocarCentroDoNo(item)
                ) {
                    return true
                }
            }
        }

        return false
    }

    // ============================================================
    // ÁRVORE DE ELEMENTOS
    // ============================================================

    private fun coletarTextoDoNo(
        node: AccessibilityNodeInfo
    ): String {
        val sb = StringBuilder()

        node.text?.let { sb.append(it).append(" ") }
        node.contentDescription?.let { sb.append(it).append(" ") }

        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue
            sb.append(coletarTextoDoNo(filho)).append(" ")
        }

        return sb.toString()
    }

    private fun coletarClicaveis(
        node: AccessibilityNodeInfo,
        nivel: Int,
        lista: MutableList<AccessibilityNodeInfo>
    ) {
        if (nivel > 8) return

        if (node.isClickable && node.isEnabled) {
            lista.add(node)
        }

        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue
            coletarClicaveis(filho, nivel + 1, lista)
        }
    }

    private fun clicarPorTexto(
        node: AccessibilityNodeInfo,
        alvo: String,
        nivel: Int
    ): Boolean {
        if (nivel > 8) return false

        val texto =
            (node.text?.toString() ?: "") +
                " " +
                (node.contentDescription?.toString() ?: "")

        if (
            texto.contains(alvo, ignoreCase = true) &&
            clicarNoOuPai(node)
        ) {
            return true
        }

        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue

            if (clicarPorTexto(filho, alvo, nivel + 1)) {
                return true
            }
        }

        return false
    }

    private fun clicarNoOuPai(
        node: AccessibilityNodeInfo
    ): Boolean {
        var atual: AccessibilityNodeInfo? = node
        var passos = 0

        while (atual != null && passos < 7) {
            if (
                atual.isClickable &&
                atual.isEnabled &&
                atual.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            ) {
                return true
            }

            atual = atual.parent
            passos++
        }

        return false
    }

    // ============================================================
    // GESTOS
    // ============================================================

    private fun tocarCoordenadas(
        x: Float,
        y: Float
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return false
        }

        val path = Path().apply {
            moveTo(x, y)
        }

        val gesture = GestureDescription.Builder()
            .addStroke(
                GestureDescription.StrokeDescription(
                    path,
                    0L,
                    60L
                )
            )
            .build()

        return dispatchGesture(gesture, null, null)
    }

    private fun tocarCentroDoNo(
        node: AccessibilityNodeInfo
    ): Boolean {
        val rect = Rect()
        node.getBoundsInScreen(rect)

        if (rect.width() <= 0 || rect.height() <= 0) {
            return false
        }

        return tocarCoordenadas(
            rect.exactCenterX(),
            rect.exactCenterY()
        )
    }

    // ============================================================
    // CAMPOS E BOTÕES
    // ============================================================

    private fun encontrarCampoEditavel(
        node: AccessibilityNodeInfo,
        nivel: Int
    ): AccessibilityNodeInfo? {
        if (nivel > 10) return null

        if (node.isEditable && node.isEnabled) {
            return node
        }

        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue

            val encontrado =
                encontrarCampoEditavel(filho, nivel + 1)

            if (encontrado != null) {
                return encontrado
            }
        }

        return null
    }

    private fun encontrarNoPorRotulo(
        node: AccessibilityNodeInfo,
        alvos: Set<String>,
        nivel: Int
    ): AccessibilityNodeInfo? {
        if (nivel > 8) return null

        val texto = (
            (node.text?.toString() ?: "") +
                " " +
                (node.contentDescription?.toString() ?: "")
            ).trim()

        if (alvos.any { texto.equals(it, ignoreCase = true) }) {
            return node
        }

        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue

            val achado =
                encontrarNoPorRotulo(filho, alvos, nivel + 1)

            if (achado != null) {
                return achado
            }
        }

        return null
    }

    private fun temBotaoOk(
        node: AccessibilityNodeInfo,
        nivel: Int
    ): Boolean {
        return encontrarNoPorRotulo(
            node,
            setOf("OK"),
            nivel
        ) != null
    }

    private fun clicarBotaoEnvio(
        node: AccessibilityNodeInfo,
        nivel: Int
    ): Boolean {
        val alvo = encontrarNoPorRotulo(
            node,
            setOf("Enviar", "Send"),
            nivel
        ) ?: return false

        if (clicarNoOuPai(alvo)) return true

        return tocarCentroDoNo(alvo)
    }

    private fun clicarBotaoOk(
        node: AccessibilityNodeInfo,
        nivel: Int
    ): Boolean {
        val alvo = encontrarNoPorRotulo(
            node,
            setOf("OK"),
            nivel
        ) ?: return false

        if (clicarNoOuPai(alvo)) {
            Log.d(TAG, "OK clicado por acessibilidade")
            return true
        }

        val tocou = tocarCentroDoNo(alvo)

        Log.d(TAG, "Tentativa de toque em OK: $tocou")

        return tocou
    }

    // ============================================================
    // LER ELEMENTOS
    // ============================================================

    private fun analisarElementos(
        node: AccessibilityNodeInfo,
        nivel: Int,
        textos: MutableList<String>
    ) {
        if (nivel > 8) return

        node.text?.toString()?.let {
            if (it.isNotBlank()) textos.add(it)
        }

        node.contentDescription?.toString()?.let {
            if (it.isNotBlank()) textos.add(it)
        }

        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue
            analisarElementos(filho, nivel + 1, textos)
        }
    }

    
    // ============================================================
    // INTERRUPÇÃO E DESTRUIÇÃO
    // ============================================================

    override fun onInterrupt() {
        Log.e(TAG, "ON_INTERRUPT: serviço interrompido pelo Android")

        cancelarTimers()
        handler.removeCallbacks(repetirConsultaSimRunnable)
        consultaSimAtiva = false
        handler.removeCallbacksAndMessages(null)

        envioEmAndamento = false
    }

    override fun onDestroy() {
        Log.e(TAG, "ON_DESTROY: serviço destruído pelo Android")

        cancelarTimers()
        handler.removeCallbacks(repetirConsultaSimRunnable)
        consultaSimAtiva = false
        handler.removeCallbacksAndMessages(null)

        envioEmAndamento = false

        super.onDestroy()
    }
}
