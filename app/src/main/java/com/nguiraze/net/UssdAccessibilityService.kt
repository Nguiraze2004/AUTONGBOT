package com.nguiraze.net

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.Normalizer

class UssdAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "NGUIRAZE_USSD"
        private const val JANELA_SESSAO_MS = 90_000L
        private const val INTERVALO_MS = 650L
        private const val ATRASO_ENVIAR_MS = 300L
        private const val MAX_TENTATIVAS = 45
        private const val MAX_TENTATIVAS_SESSAO = 140
    }

    private val preferencias by lazy {
        getSharedPreferences("ussd_debug", MODE_PRIVATE)
    }

    private val pedidoPrefs by lazy {
        getSharedPreferences("ussd_pedido_ativo", MODE_PRIVATE)
    }

    private val clipboard by lazy {
        getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
    }

    private val handler = Handler(Looper.getMainLooper())

    // 1 = Serviços de Internet -> 7
    // 2 = Transferir megas -> 2
    // 3 = Número do destinatário
    // 4 = Quantidade de MB
    // 5 = Aguardar resultado final da operadora
    private var passoAtual = 1
    private var chaveSessaoAtual = ""
    private var ultimoCodigoPreenchidoNoPasso = ""
    private var ultimoPassoPreenchido = -1

    private var tentativasLeitura = 0
    private var tentativasGlobaisSessao = 0

    private var ultimoEnvioMs = 0L
    private var ultimoCliqueSimMs = 0L
    private var ultimoLogSimMs = 0L

    private var envioEmAndamento = false
    private var respostaTentadaNoPasso = false
    private var resultadoJaTratado = false
    private var verificacaoAtiva = false

    private val repetirLeituraRunnable = object : Runnable {
        override fun run() {
            val agora = System.currentTimeMillis()
            val (valida, dados) = sessaoAtualValida(agora)
            if (!valida) {
                verificacaoAtiva = false
                if (pedidoPrefs.getBoolean("ativo", false)) {
                    registarDiagnosticoSessao(
                        id = dados.first,
                        timestamp = dados.second,
                        estado = "ENCERRADO_TIMEOUT",
                        resultado = "Sessão USSD expirada ou inválida durante leitura",
                        erro = "Janela de ${JANELA_SESSAO_MS} ms esgotada ou ID/timestamp inválido"
                    )
                    encerrarExecucao("ENCERRADO_TIMEOUT")
                }
                return
            }

            sincronizarSessao(dados.first, dados.second)

            if (tentativasLeitura >= MAX_TENTATIVAS || tentativasGlobaisSessao >= MAX_TENTATIVAS_SESSAO) {
                verificacaoAtiva = false
                finalizarPorTimeout()
                return
            }

            tentativasLeitura++
            tentativasGlobaisSessao++

            val raiz = rootInActiveWindow
            if (raiz != null) {
                val pacoteAtual = raiz.packageName?.toString().orEmpty()
                if (pacoteAtual.isNotBlank() && pacoteAtual != applicationContext.packageName) {
                    val textos = mutableListOf<String>()
                    analisarElementos(raiz, 0, textos)
                    val leitura = textos.distinct().joinToString("\n").trim()
                    if (leitura.isNotBlank()) {
                        processarJanela(raiz, pacoteAtual, leitura)
                    }
                }
            }

            val aindaValida = sessaoAtualValida(System.currentTimeMillis()).first
            if (
                aindaValida &&
                verificacaoAtiva &&
                tentativasLeitura < MAX_TENTATIVAS &&
                tentativasGlobaisSessao < MAX_TENTATIVAS_SESSAO
            ) {
                handler.postDelayed(this, INTERVALO_MS)
            } else {
                verificacaoAtiva = false
            }
        }
    }

    private fun registarDiagnosticoSessao(
        id: String,
        timestamp: Long,
        estado: String,
        resultado: String,
        erro: String,
        assinatura: String = ""
    ) {
        preferencias.edit()
            .putString("sessao_id", id)
            .putLong("sessao_inicio_ms", timestamp)
            .putString("ultima_assinatura", assinatura)
            .putLong("hora_ultima_assinatura", if (assinatura.isNotBlank()) System.currentTimeMillis() else 0L)
            .putString("ultimo_resultado", resultado)
            .putString("ultimo_estado_ussd", estado)
            .putString("ultimo_erro_ussd", erro)
            .apply()
    }

    private fun sincronizarSessao(idPedido: String, tsPedido: Long) {
        val novaChave = "$idPedido|$tsPedido"
        if (novaChave.isBlank() || novaChave == chaveSessaoAtual) return

        val chaveAnterior = chaveSessaoAtual
        chaveSessaoAtual = novaChave

        val passoPersistido = pedidoPrefs.getInt("passo_sessao", 1).coerceIn(1, 5)
        val estadoDebug = (preferencias.getString("ultimo_estado_ussd", "") ?: "").trim()
        val sessaoDebugId = (preferencias.getString("sessao_id", "") ?: "").trim()
        val tsDebugInicio = preferencias.getLong("sessao_inicio_ms", 0L)

        val mesmaSessaoReativada = chaveAnterior.isEmpty() &&
            sessaoDebugId == idPedido &&
            tsDebugInicio == tsPedido &&
            estadoDebug == "EM_CURSO"

        passoAtual = if (mesmaSessaoReativada) passoPersistido else 1
        ultimoCodigoPreenchidoNoPasso = ""
        ultimoPassoPreenchido = -1
        tentativasLeitura = 0
        tentativasGlobaisSessao = 0
        ultimoEnvioMs = 0L
        ultimoCliqueSimMs = 0L
        envioEmAndamento = false
        respostaTentadaNoPasso = false
        resultadoJaTratado = false

        if (!mesmaSessaoReativada) {
            pedidoPrefs.edit().putInt("passo_sessao", passoAtual).apply()
            registarDiagnosticoSessao(
                id = idPedido,
                timestamp = tsPedido,
                estado = "EM_CURSO",
                resultado = "",
                erro = "Sessão USSD iniciada no passo $passoAtual",
                assinatura = ""
            )
        } else {
            preferencias.edit()
                .putString("ultimo_erro_ussd", "Sessão $idPedido recuperada no passo $passoAtual após reinício do serviço")
                .apply()
        }
    }

    private fun atualizarPassoSessao(novoPasso: Int) {
        passoAtual = novoPasso.coerceIn(1, 5)
        ultimoCodigoPreenchidoNoPasso = ""
        ultimoPassoPreenchido = -1
        pedidoPrefs.edit().putInt("passo_sessao", passoAtual).apply()
    }

    private fun sessaoAtualValida(agora: Long): Pair<Boolean, Triple<String, Long, Int>> {
        val ativo = pedidoPrefs.getBoolean("ativo", false)
        val id = (pedidoPrefs.getString("id", "") ?: "").trim()
        val ts = pedidoPrefs.getLong("timestamp", 0L)
        val sim = pedidoPrefs.getInt("sim", 1).coerceIn(1, 2)
        val valida = ativo &&
            id.isNotBlank() &&
            ts > 0L &&
            (agora - ts) in 0..JANELA_SESSAO_MS
        return valida to Triple(id, ts, sim)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val pacoteEvento = event.packageName?.toString().orEmpty()
        if (pacoteEvento == applicationContext.packageName) return

        val raiz = rootInActiveWindow ?: return
        val pacote = raiz.packageName?.toString()?.takeIf { it.isNotBlank() } ?: pacoteEvento
        if (pacote.isBlank() || pacote == applicationContext.packageName) return

        val textos = mutableListOf<String>()
        analisarElementos(raiz, 0, textos)
        val leitura = textos.distinct().joinToString("\n").trim()
        if (leitura.isBlank()) return

        val agora = System.currentTimeMillis()
        val pedidoAtivo = pedidoPrefs.getBoolean("ativo", false)
        val (sessaoValida, dadosSessao) = sessaoAtualValida(agora)
        val (idPedido, timestampPedido, simDesejado) = dadosSessao

        preferencias.edit()
            .putString("ultima_leitura", leitura)
            .putString("ultima_janela", pacote)
            .putBoolean("sessao_ativa", sessaoValida)
            .apply()

        Log.d(TAG, "[$pacote | passo=$passoAtual | ativo=$sessaoValida]\n$leitura")

        if (!sessaoValida) {
            cancelarTimers()
            if (pedidoAtivo) {
                registarDiagnosticoSessao(
                    id = idPedido,
                    timestamp = timestampPedido,
                    estado = "ENCERRADO_TIMEOUT",
                    resultado = "Sessão USSD inválida ou expirada",
                    erro = "ID ausente/inválido ou janela de sessão excedida"
                )
                encerrarExecucao("ENCERRADO_TIMEOUT")
            }
            return
        }

        sincronizarSessao(idPedido, timestampPedido)

        val janelaSimOuMarcador = ehDialogoEscolhaSim(leitura) || ehTelaMarcadorOuChamada(pacote, leitura)
        if (janelaSimOuMarcador && agora - ultimoLogSimMs > 1500L) {
            ultimoLogSimMs = agora
            registarDiagnosticoBotoesSim(raiz, 0)
        }

        if (ehDialogoEscolhaSim(leitura)) {
            if (agora - ultimoCliqueSimMs < 1200L) return

            if (selecionarCartaoSim(raiz, simDesejado)) {
                ultimoCliqueSimMs = agora
                atualizarPassoSessao(1)
                tentativasLeitura = 0
                respostaTentadaNoPasso = false
                preferencias.edit()
                    .putString("ultimo_erro_ussd", "Cartão SIM $simDesejado selecionado no diálogo")
                    .apply()
                iniciarTentativas()
                Log.d(TAG, "SIM $simDesejado selecionado")
            } else {
                preferencias.edit()
                    .putString("ultimo_erro_ussd", "Diálogo de SIM detetado mas opção SIM $simDesejado não encontrada")
                    .apply()
            }
            return
        }

        if (!ehJanelaSistemaOuTelefone(raiz, pacote, leitura)) {
            return
        }

        processarJanela(raiz, pacote, leitura)
    }

    private fun registarDiagnosticoBotoesSim(node: AccessibilityNodeInfo, nivel: Int = 0) {
        if (nivel > 9) return

        val texto = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val viewId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2) {
            node.viewIdResourceName.orEmpty()
        } else {
            ""
        }
        val classe = node.className?.toString().orEmpty()
        val rect = Rect()
        node.getBoundsInScreen(rect)

        val temPista = texto.isNotEmpty() ||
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

    private fun fimDeSessaoSemCampo(
        normalizada: String,
        temCampoEditavel: Boolean,
        pareceConfirmacao: Boolean,
        emProcessamento: Boolean,
        agora: Long
    ): Boolean {
        if (passoAtual < 5 || temCampoEditavel || pareceConfirmacao || emProcessamento) {
            return false
        }
        if (ultimoEnvioMs <= 0L || (agora - ultimoEnvioMs) < 1_800L || normalizada.isBlank()) {
            return false
        }
        val pistasTerminais = listOf(
            "ussd",
            "mmi",
            "servico",
            "transfer",
            "saldo",
            "mb",
            "gb",
            "numero",
            "pedido",
            "operacao",
            "transacao",
            "sessao",
            "codigo"
        )
        return pistasTerminais.any { normalizada.contains(it) }
    }

    private fun processarJanela(
        raiz: AccessibilityNodeInfo,
        pacote: String,
        leitura: String
    ) {
        val agora = System.currentTimeMillis()
        val (sessaoValida, dadosSessao) = sessaoAtualValida(agora)
        if (!sessaoValida) return
        if (envioEmAndamento) return
        if (!ehJanelaSistemaOuTelefone(raiz, pacote, leitura)) return

        val (idPedido, timestampPedido, _) = dadosSessao
        sincronizarSessao(idPedido, timestampPedido)

        val normalizada = normalizarTexto(leitura)
        val temCampoEditavel = encontrarCampoEditavel(raiz, 0) != null

        val frasesDeSucesso = listOf(
            "transferiste com sucesso",
            "transferencia com sucesso",
            "transferencia concluida",
            "transferencia realizada com sucesso",
            "transferencia foi concluida com sucesso",
            "transferencia foi realizada com sucesso"
        )

        val mensagemSucesso = !temCampoEditavel &&
            passoAtual >= 4 &&
            frasesDeSucesso.any { normalizada.contains(it) }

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
            "limite excedido"
        )

        val mensagemFalha = !temCampoEditavel &&
            passoAtual >= 1 &&
            (
                frasesDeFalha.any { normalizada.contains(it) } ||
                    (normalizada.contains("msisdn") && normalizada.contains("is invalid"))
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

        val terminouSemCampo = fimDeSessaoSemCampo(
            normalizada = normalizada,
            temCampoEditavel = temCampoEditavel,
            pareceConfirmacao = pareceConfirmacao,
            emProcessamento = emProcessamento,
            agora = agora
        )

        if ((mensagemSucesso || mensagemFalha || terminouSemCampo) && !resultadoJaTratado) {
            resultadoJaTratado = true
            cancelarTimers()

            val megas = pedidoPrefs.getInt("megas", 0)
            val numero = (pedidoPrefs.getString("numero", "") ?: "").trim()

            if (mensagemSucesso) {
                val numeroConfirmado = extrairNumeroConfirmado(normalizada, numero)
                val megasConfirmados = extrairMegasConfirmados(normalizada, megas)

                if (numeroConfirmado != null && megasConfirmados != null && megasConfirmados > 0) {
                    val clicouOk = clicarBotaoOk(raiz, 0)
                    val assinatura = "$numeroConfirmado-$megasConfirmados"

                    registarDiagnosticoSessao(
                        id = idPedido,
                        timestamp = timestampPedido,
                        estado = "CONCLUIDO",
                        resultado = "CONCLUIDO: $megasConfirmados MB para $numeroConfirmado",
                        erro = if (clicouOk) "Sucesso confirmado com número e MB exatos; OK acionado"
                        else "Sucesso confirmado com número e MB exatos",
                        assinatura = assinatura
                    )

                    encerrarExecucao("CONCLUIDO")
                    return
                } else {
                    val clicouOk = clicarBotaoOk(raiz, 0)
                    val motivoIncerto = when {
                        numeroConfirmado == null && megasConfirmados == null ->
                            "Número e MB não confirmados na mensagem de sucesso"
                        numeroConfirmado == null ->
                            "Número do destinatário não confirmado na mensagem de sucesso"
                        else ->
                            "Quantidade de MB não confirmada na mensagem de sucesso"
                    }

                    registarDiagnosticoSessao(
                        id = idPedido,
                        timestamp = timestampPedido,
                        estado = "INCERTO",
                        resultado = "INCERTO: $normalizada",
                        erro = if (clicouOk) "$motivoIncerto; OK acionado" else motivoIncerto,
                        assinatura = ""
                    )

                    encerrarExecucao("INCERTO")
                    return
                }
            }

            if (mensagemFalha) {
                val clicouOk = clicarBotaoOk(raiz, 0)
                registarDiagnosticoSessao(
                    id = idPedido,
                    timestamp = timestampPedido,
                    estado = "FALHOU",
                    resultado = "FALHOU: $normalizada",
                    erro = if (clicouOk) "Falha da operadora confirmada no passo $passoAtual; OK acionado"
                    else "Falha da operadora confirmada no passo $passoAtual",
                    assinatura = ""
                )

                encerrarExecucao("FALHOU")
                return
            }

            val clicouOk = clicarBotaoOk(raiz, 0)
            registarDiagnosticoSessao(
                id = idPedido,
                timestamp = timestampPedido,
                estado = "INCERTO",
                resultado = "INCERTO: $normalizada",
                erro = if (clicouOk) "Resposta final USSD ambígua sem confirmação explícita; OK acionado"
                else "Resposta final USSD ambígua sem confirmação explícita",
                assinatura = ""
            )

            encerrarExecucao("INCERTO")
            return
        }

        if (respostaTentadaNoPasso) return
        if (agora - ultimoEnvioMs < 700L) return

        val numero = (pedidoPrefs.getString("numero", "") ?: "").trim()
        val megas = pedidoPrefs.getInt("megas", 0)

        val resposta = resolverPassoAtual(normalizada, numero, megas)
        if (resposta == null) {
            if (passoAtual == 1 && !normalizada.contains("servicos de internet") && !normalizada.contains("servico de internet")) {
                preferencias.edit()
                    .putString("ultimo_erro_ussd", "A aguardar menu *162# no passo $passoAtual")
                    .apply()
            }
            if (!verificacaoAtiva) iniciarTentativas()
            return
        }

        if (respostaTentadaNoPasso || (ultimoPassoPreenchido == passoAtual && ultimoCodigoPreenchidoNoPasso == resposta)) {
            if (!verificacaoAtiva) iniciarTentativas()
            return
        }

        preencherEAguardarEnviar(resposta)
    }

    private fun extrairNumeroConfirmado(textoNormalizado: String, numeroEsperado: String): String? {
        val limpoEsperado = numeroEsperado.filter { it.isDigit() }
        if (limpoEsperado.length < 7) return null

        val esperadoSemPrefixo = if (limpoEsperado.length == 12 && limpoEsperado.startsWith("258")) {
            limpoEsperado.removePrefix("258")
        } else {
            limpoEsperado
        }

        val ocorrencias = Regex("""\b(?:258)?\d{7,12}\b""")
            .findAll(textoNormalizado)
            .map { match ->
                val dig = match.value.filter { it.isDigit() }
                if (dig.length == 12 && dig.startsWith("258")) dig.removePrefix("258") else dig
            }
            .toList()

        return if (ocorrencias.any { it == esperadoSemPrefixo }) {
            esperadoSemPrefixo
        } else {
            null
        }
    }

    private fun extrairMegasConfirmados(textoNormalizado: String, megasEsperados: Int): Int? {
        if (megasEsperados <= 0) return null

        val padraoQuantidade = Regex("""\b(\d{1,6})\s*(?:mb|megas?|gb)\b""")
        val valores = padraoQuantidade.findAll(textoNormalizado).mapNotNull { match ->
            val qtd = match.groupValues.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
            val unidade = match.value.lowercase()
            if (unidade.contains("gb")) qtd * 1024 else qtd
        }.toList()

        return if (valores.any { it == megasEsperados }) {
            megasEsperados
        } else {
            null
        }
    }

    private fun resolverPassoAtual(
        textoNormalizado: String,
        numeroCliente: String,
        megas: Int
    ): String? {
        return when {
            passoAtual == 4 && (
                textoNormalizado.contains("saldo de dados") ||
                    textoNormalizado.contains("quantos megas pretendes transferir") ||
                    textoNormalizado.contains("quantidade de megas") ||
                    textoNormalizado.contains("quantidade de mb")
                ) -> {
                if (megas > 0) megas.toString() else null
            }

            passoAtual == 3 && (
                textoNormalizado.contains("numero do recipiente") ||
                    textoNormalizado.contains("numero do destinatario") ||
                    textoNormalizado.contains("digite o numero")
                ) -> {
                val limpo = numeroCliente.filter { it.isDigit() }
                if (limpo.length >= 9) limpo else null
            }

            passoAtual == 1 && (
                textoNormalizado.contains("servicos de internet") ||
                    textoNormalizado.contains("servico de internet")
                ) -> "7"

            passoAtual == 2 && textoNormalizado.contains("transferir megas") -> "2"

            else -> null
        }
    }

    private fun lerTextoExatoCampo(campo: AccessibilityNodeInfo): String {
        val raw = campo.text?.toString().orEmpty()
        return raw.trim()
    }

    private fun textoNoCampoCorrespondeExato(campo: AccessibilityNodeInfo, esperado: String): Boolean {
        val atual = lerTextoExatoCampo(campo)
        val alvo = esperado.trim()
        return alvo.isNotEmpty() && atual == alvo
    }

    private fun limparCampoAntesDePreencher(campo: AccessibilityNodeInfo, textoAlvo: String): Boolean {
        val atual = lerTextoExatoCampo(campo)
        if (atual.isEmpty()) return true

        val argsVazio = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        }
        if (campo.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, argsVazio) &&
            lerTextoExatoCampo(campo).isEmpty()
        ) {
            return true
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2) {
            val fim = campo.text?.length ?: atual.length
            if (fim > 0) {
                val selArgs = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, fim)
                }
                campo.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
                val argsSubstituir = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        textoAlvo.trim()
                    )
                }
                if (campo.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, argsSubstituir) &&
                    textoNoCampoCorrespondeExato(campo, textoAlvo)
                ) {
                    return true
                }
            }
        }

        return lerTextoExatoCampo(campo).isEmpty()
    }

    private fun preencherCampoTexto(
        campo: AccessibilityNodeInfo,
        texto: String
    ): Boolean {
        val esperado = texto.trim()
        if (esperado.isEmpty()) return false

        campo.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        campo.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        if (textoNoCampoCorrespondeExato(campo, esperado)) {
            return true
        }

        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                esperado
            )
        }

        if (campo.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) &&
            textoNoCampoCorrespondeExato(campo, esperado)
        ) {
            return true
        }

        val cm = clipboard ?: return false
        val campoLimpo = limparCampoAntesDePreencher(campo, esperado)
        if (textoNoCampoCorrespondeExato(campo, esperado)) {
            return true
        }
        if (!campoLimpo) {
            return false
        }

        cm.setPrimaryClip(ClipData.newPlainText("ussd_input", esperado))
        if (!campo.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
            return false
        }

        val raizRefrescada = rootInActiveWindow
        val campoRefrescado = if (raizRefrescada != null) {
            encontrarCampoEditavel(raizRefrescada, 0)
        } else {
            campo
        }

        return campoRefrescado != null && textoNoCampoCorrespondeExato(campoRefrescado, esperado)
    }

    private fun preencherEAguardarEnviar(texto: String) {
        val esperado = texto.trim()
        if (esperado.isEmpty()) return
        if (envioEmAndamento || respostaTentadaNoPasso) return

        val raizAtual = rootInActiveWindow
        if (raizAtual == null) {
            preferencias.edit()
                .putString("ultimo_erro_ussd", "Janela USSD indisponível para preencher '$esperado' no passo $passoAtual")
                .apply()
            if (!verificacaoAtiva) iniciarTentativas()
            return
        }

        val campo = encontrarCampoEditavel(raizAtual, 0)
        if (campo == null) {
            preferencias.edit()
                .putString("ultimo_erro_ussd", "Campo editável não encontrado no passo $passoAtual para '$esperado'")
                .apply()
            if (!verificacaoAtiva) iniciarTentativas()
            return
        }

        envioEmAndamento = true
        respostaTentadaNoPasso = true
        ultimoCodigoPreenchidoNoPasso = esperado
        ultimoPassoPreenchido = passoAtual
        cancelarTimers()

        val passoDoEnvio = passoAtual
        val preencheu = preencherCampoTexto(campo, esperado)

        if (!preencheu) {
            envioEmAndamento = false
            respostaTentadaNoPasso = false
            ultimoCodigoPreenchidoNoPasso = ""
            ultimoPassoPreenchido = -1
            preferencias.edit()
                .putString("ultimo_erro_ussd", "Falha ao confirmar igualdade exata de '$esperado' no campo (passo $passoDoEnvio)")
                .apply()
            iniciarTentativas()
            return
        }

        preferencias.edit()
            .putString("ultimo_erro_ussd", "Valor exato '$esperado' confirmado no campo; a aguardar envio (passo $passoDoEnvio)")
            .apply()

        handler.postDelayed({
            try {
                val (sessaoValida, _) = sessaoAtualValida(System.currentTimeMillis())
                if (!sessaoValida) return@postDelayed
                if (passoAtual != passoDoEnvio) return@postDelayed

                val janela = rootInActiveWindow
                if (janela == null) {
                    preferencias.edit()
                        .putString("ultimo_erro_ussd", "Janela fechou antes de clicar Enviar para '$esperado'")
                        .apply()
                    respostaTentadaNoPasso = false
                    ultimoCodigoPreenchidoNoPasso = ""
                    ultimoPassoPreenchido = -1
                    iniciarTentativas()
                    return@postDelayed
                }

                val campoVerificado = encontrarCampoEditavel(janela, 0)
                if (campoVerificado != null && !textoNoCampoCorrespondeExato(campoVerificado, esperado)) {
                    val valorAtualErrado = lerTextoExatoCampo(campoVerificado)
                    if (!preencherCampoTexto(campoVerificado, esperado)) {
                        preferencias.edit()
                            .putString(
                                "ultimo_erro_ussd",
                                "Divergência no campo antes de Enviar (atual='$valorAtualErrado', esperado='$esperado')"
                            )
                            .apply()
                        respostaTentadaNoPasso = false
                        ultimoCodigoPreenchidoNoPasso = ""
                        ultimoPassoPreenchido = -1
                        iniciarTentativas()
                        return@postDelayed
                    }
                }

                val campoFinal = encontrarCampoEditavel(janela, 0)
                if (campoFinal == null || !textoNoCampoCorrespondeExato(campoFinal, esperado)) {
                    val valorFinal = campoFinal?.let { lerTextoExatoCampo(it) }.orEmpty()
                    preferencias.edit()
                        .putString(
                            "ultimo_erro_ussd",
                            "Bloqueado clique Enviar: texto não corresponde exatamente (atual='$valorFinal', esperado='$esperado')"
                        )
                        .apply()
                    respostaTentadaNoPasso = false
                    ultimoCodigoPreenchidoNoPasso = ""
                    ultimoPassoPreenchido = -1
                    iniciarTentativas()
                    return@postDelayed
                }

                val clicou = clicarBotaoEnvio(janela, 0)

                if (clicou) {
                    ultimoEnvioMs = System.currentTimeMillis()
                    val proximo = when (passoDoEnvio) {
                        1 -> 2
                        2 -> 3
                        3 -> 4
                        4 -> 5
                        else -> 5
                    }
                    atualizarPassoSessao(proximo)
                    preferencias.edit()
                        .putString("ultimo_erro_ussd", "Enviado '$esperado' com igualdade exata; próximo passo=$passoAtual")
                        .apply()
                    Log.d(TAG, "Resposta enviada: $esperado | próximo passo=$passoAtual")
                    respostaTentadaNoPasso = false
                    iniciarTentativas()
                } else {
                    preferencias.edit()
                        .putString("ultimo_erro_ussd", "Botão Enviar/Send não encontrado para '$esperado' (passo $passoDoEnvio)")
                        .apply()
                    respostaTentadaNoPasso = false
                    ultimoCodigoPreenchidoNoPasso = ""
                    ultimoPassoPreenchido = -1
                    iniciarTentativas()
                }
            } finally {
                envioEmAndamento = false
            }
        }, ATRASO_ENVIAR_MS)
    }

    private fun iniciarTentativas() {
        if (tentativasGlobaisSessao >= MAX_TENTATIVAS_SESSAO) {
            verificacaoAtiva = false
            finalizarPorTimeout()
            return
        }
        handler.removeCallbacks(repetirLeituraRunnable)
        tentativasLeitura = 0
        verificacaoAtiva = true
        handler.postDelayed(repetirLeituraRunnable, INTERVALO_MS)
    }

    private fun cancelarTimers() {
        handler.removeCallbacks(repetirLeituraRunnable)
        verificacaoAtiva = false
        tentativasLeitura = 0
    }

    private fun finalizarPorTimeout() {
        if (!pedidoPrefs.getBoolean("ativo", false)) return

        val idPedido = (pedidoPrefs.getString("id", "") ?: "").trim()
        val timestampPedido = pedidoPrefs.getLong("timestamp", 0L)
        val motivo = if (passoAtual >= 5) {
            "Tempo esgotado sem resultado final da operadora"
        } else {
            "Tempo esgotado aguardando passo $passoAtual"
        }

        registarDiagnosticoSessao(
            id = idPedido,
            timestamp = timestampPedido,
            estado = "ENCERRADO_TIMEOUT",
            resultado = motivo,
            erro = motivo,
            assinatura = ""
        )

        Log.d(TAG, motivo)
        encerrarExecucao("ENCERRADO_TIMEOUT")
    }

    private fun encerrarExecucao(motivo: String) {
        cancelarTimers()
        envioEmAndamento = false
        respostaTentadaNoPasso = false
        resultadoJaTratado = false
        ultimoCodigoPreenchidoNoPasso = ""
        ultimoPassoPreenchido = -1
        passoAtual = 1
        ultimoEnvioMs = 0L

        pedidoPrefs.edit()
            .putBoolean("ativo", false)
            .putInt("passo_sessao", 1)
            .putString("ultimo_fim_motivo", motivo)
            .commit()

        sendBroadcast(
            Intent("com.nguiraze.net.USSD_TERMINADO")
                .setPackage(applicationContext.packageName)
        )

        Log.d(TAG, "Execução encerrada: $motivo")
    }

    private fun normalizarTexto(entrada: String): String {
        val semAcento = Normalizer.normalize(entrada.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return semAcento.split(Regex("\\s+")).filter { it.isNotBlank() }.joinToString(" ").trim()
    }

    private fun ehTelaMarcadorOuChamada(pacote: String, leitura: String): Boolean {
        val p = pacote.lowercase()
        val l = normalizarTexto(leitura)
        return p.contains("dialer") ||
            p.contains("incallui") ||
            p.contains("telecom") ||
            l.contains("*162#") ||
            l.contains("placa sim")
    }

    private fun ehJanelaSistemaOuTelefone(
        raiz: AccessibilityNodeInfo,
        pacote: String,
        leitura: String
    ): Boolean {
        val p = pacote.lowercase()
        val l = normalizarTexto(leitura)

        val pacoteTelefoneOuUssd = p.contains("phone") ||
            p.contains("dialer") ||
            p.contains("incallui") ||
            p.contains("telecom") ||
            p.contains("stk") ||
            p.contains("ussd")

        if (pacoteTelefoneOuUssd) {
            return true
        }

        val temCampoEditavel = encontrarCampoEditavel(raiz, 0) != null
        val temBotaoEnvio = encontrarNoPorRotulo(raiz, setOf("Enviar", "Send"), 0) != null
        val temConteudoUssd = l.contains("servicos de internet") ||
            l.contains("servico de internet") ||
            l.contains("transferir megas") ||
            l.contains("saldo de dados") ||
            l.contains("numero do recipiente") ||
            l.contains("numero do destinatario") ||
            l.contains("quantidade de mb") ||
            l.contains("quantidade de megas") ||
            l.contains("transferiste com sucesso") ||
            l.contains("transferencia com sucesso") ||
            l.contains("transacao sem sucesso") ||
            l.contains("ussd code running") ||
            l.contains("*162#")

        return temConteudoUssd || (temCampoEditavel && temBotaoEnvio)
    }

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

    private fun selecionarCartaoSim(root: AccessibilityNodeInfo, simDesejado: Int): Boolean {
        val rotulo = if (simDesejado == 2) "SIM 2" else "SIM 1"
        val rotuloAlternativo = if (simDesejado == 2) "Cartão 2" else "Cartão 1"

        if (clicarPorTexto(root, rotulo, 0) || clicarPorTexto(root, rotuloAlternativo, 0)) {
            return true
        }

        val clicaveis = mutableListOf<AccessibilityNodeInfo>()
        coletarClicaveis(root, 0, clicaveis)

        for (item in clicaveis) {
            val texto = normalizarTexto(coletarTextoDoNo(item))
            if (texto.isBlank()) continue
            if (simDesejado == 1 && (texto.contains("sim 1") || texto.contains("cartao 1"))) {
                if (item.performAction(AccessibilityNodeInfo.ACTION_CLICK) || tocarCentroDoNo(item)) {
                    return true
                }
            }
            if (simDesejado == 2 && (texto.contains("sim 2") || texto.contains("cartao 2"))) {
                if (item.performAction(AccessibilityNodeInfo.ACTION_CLICK) || tocarCentroDoNo(item)) {
                    return true
                }
            }
        }

        return false
    }

    private fun coletarTextoDoNo(node: AccessibilityNodeInfo): String {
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
        if (node.isClickable && node.isEnabled) lista.add(node)
        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue
            coletarClicaveis(filho, nivel + 1, lista)
        }
    }

    private fun clicarPorTexto(node: AccessibilityNodeInfo, alvo: String, nivel: Int): Boolean {
        if (nivel > 8) return false
        val texto = (node.text?.toString() ?: "") + " " + (node.contentDescription?.toString() ?: "")
        if (texto.contains(alvo, ignoreCase = true) && clicarNoOuPai(node)) return true
        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue
            if (clicarPorTexto(filho, alvo, nivel + 1)) return true
        }
        return false
    }

    private fun clicarNoOuPai(node: AccessibilityNodeInfo): Boolean {
        var atual: AccessibilityNodeInfo? = node
        var passos = 0
        while (atual != null && passos < 7) {
            if (atual.isClickable && atual.isEnabled && atual.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            atual = atual.parent
            passos++
        }
        return false
    }

    private fun tocarCoordenadas(x: Float, y: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 60L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun tocarCentroDoNo(node: AccessibilityNodeInfo): Boolean {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return false
        return tocarCoordenadas(rect.exactCenterX(), rect.exactCenterY())
    }

    private fun encontrarCampoEditavel(node: AccessibilityNodeInfo, nivel: Int): AccessibilityNodeInfo? {
        if (nivel > 10) return null
        if (node.isEditable && node.isEnabled) return node
        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue
            val encontrado = encontrarCampoEditavel(filho, nivel + 1)
            if (encontrado != null) return encontrado
        }
        return null
    }

    private fun encontrarNoPorRotulo(
        node: AccessibilityNodeInfo,
        alvos: Set<String>,
        nivel: Int
    ): AccessibilityNodeInfo? {
        if (nivel > 8) return null
        val texto = ((node.text?.toString() ?: "") + " " + (node.contentDescription?.toString() ?: "")).trim()
        if (alvos.any { texto.equals(it, ignoreCase = true) }) return node
        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue
            val achado = encontrarNoPorRotulo(filho, alvos, nivel + 1)
            if (achado != null) return achado
        }
        return null
    }

    private fun clicarBotaoEnvio(node: AccessibilityNodeInfo, nivel: Int): Boolean {
        val alvo = encontrarNoPorRotulo(node, setOf("Enviar", "Send"), nivel) ?: return false
        if (clicarNoOuPai(alvo)) return true
        return tocarCentroDoNo(alvo)
    }

    private fun clicarBotaoOk(node: AccessibilityNodeInfo, nivel: Int): Boolean {
        val alvo = encontrarNoPorRotulo(node, setOf("OK"), nivel) ?: return false
        if (clicarNoOuPai(alvo)) {
            Log.d(TAG, "OK clicado por acessibilidade")
            return true
        }
        val tocou = tocarCentroDoNo(alvo)
        Log.d(TAG, "Tentativa de toque em OK: $tocou")
        return tocou
    }

    private fun analisarElementos(node: AccessibilityNodeInfo, nivel: Int, textos: MutableList<String>) {
        if (nivel > 8) return
        node.text?.toString()?.let { if (it.isNotBlank()) textos.add(it) }
        node.contentDescription?.toString()?.let { if (it.isNotBlank()) textos.add(it) }
        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue
            analisarElementos(filho, nivel + 1, textos)
        }
    }

    private fun acordarEcraLocal() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isInteractive) {
                @Suppress("DEPRECATION")
                val wl = pm.newWakeLock(
                    PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "NGUIRAZE_NET:WakeUssdService"
                )
                wl.acquire(3_000L)
            }
        } catch (_: Exception) {
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        acordarEcraLocal()
        Log.i(TAG, "Serviço de acessibilidade USSD conectado.")
    }

    override fun onInterrupt() {
        Log.e(TAG, "⚠️ ON_INTERRUPT: serviço interrompido pelo Android")
        cancelarTimers()
        handler.removeCallbacksAndMessages(null)
        envioEmAndamento = false
        preferencias.edit()
            .putString("ultimo_erro_ussd", "Serviço de acessibilidade interrompido pelo sistema")
            .apply()
    }

    override fun onDestroy() {
        Log.e(TAG, "⚠️ ON_DESTROY: serviço destruído pelo Android")
        cancelarTimers()
        handler.removeCallbacksAndMessages(null)
        envioEmAndamento = false
        super.onDestroy()
    }
}
