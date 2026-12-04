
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
        private const val MAX_TENTATIVAS = 20
        private const val INTERVALO_MS = 500L
        private const val ATRASO_ENVIAR_MS = 500L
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
    // 3 = Número do recipiente
    // 4 = Quantidade de MB
    // 5 = Aguardar resultado

    private var passoAtual = 1
    private var tentativasLeitura = 0
    private var pacoteUltimaJanela = ""

    private var ultimoEnvioMs = 0L
    private var ultimoCliqueSimMs = 0L

    private var envioEmAndamento = false
    private var respostaTentadaNoPasso = false
    private var resultadoJaTratado = false
    private var verificacaoAtiva = false

    private val repetirLeituraRunnable = object : Runnable {
        override fun run() {

            if (!pedidoPrefs.getBoolean("ativo", false)) {
                verificacaoAtiva = false
                return
            }

            if (tentativasLeitura >= MAX_TENTATIVAS) {
                verificacaoAtiva = false

                finalizarPorTimeout()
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
                    processarJanela(
                        raiz,
                        pacoteUltimaJanela,
                        leitura
                    )
                }
            }

            if (
                pedidoPrefs.getBoolean("ativo", false) &&
                verificacaoAtiva &&
                tentativasLeitura < MAX_TENTATIVAS
            ) {
                handler.postDelayed(this, INTERVALO_MS)
            } else {
                verificacaoAtiva = false
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val pacote = event.packageName?.toString()
            ?: "Desconhecida"

        if (pacote == "com.nguiraze.net") return

        val raiz = rootInActiveWindow ?: return

        val textos = mutableListOf<String>()

        event.text?.forEach {
            if (it.toString().isNotBlank()) {
                textos.add(it.toString())
            }
        }

        analisarElementos(raiz, 0, textos)

        val leitura = textos.distinct()
            .joinToString("\n")
            .trim()

        if (leitura.isBlank()) return

        val agora = System.currentTimeMillis()

        val pedidoAtivo = pedidoPrefs.getBoolean("ativo", false)
        val timestampPedido = pedidoPrefs.getLong("timestamp", 0L)

        val sessaoValida = pedidoAtivo &&
            (agora - timestampPedido in 0..90_000L)

        preferencias.edit()
            .putString("ultima_leitura", leitura)
            .putString("ultima_janela", pacote)
            .putBoolean("sessao_ativa", sessaoValida)
            .apply()

        Log.d(
            TAG,
            "[$pacote | passo=$passoAtual | ativo=$sessaoValida]\n$leitura"
        )

        if (!sessaoValida) {
            cancelarTimers()

            if (pedidoAtivo) {
                encerrarExecucao("SESSAO_EXPIRADA")
            }

            return
        }

        pacoteUltimaJanela = pacote

        // Seleção do SIM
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

                Log.d(TAG, "SIM $simDesejado selecionado")
            }

            return
        }

        if (!ehJanelaSistemaOuTelefone(pacote, leitura)) {
            return
        }

        processarJanela(raiz, pacote, leitura)
    }

    private fun processarJanela(
        raiz: AccessibilityNodeInfo,
        pacote: String,
        leitura: String
    ) {

        if (!pedidoPrefs.getBoolean("ativo", false)) return
        if (envioEmAndamento) return

        val agora = System.currentTimeMillis()

        val normalizada = normalizarTexto(leitura)

        val temOk = temBotaoOk(raiz, 0)
        val temCampoEditavel =
            encontrarCampoEditavel(raiz, 0) != null

        val mensagemSucesso =
            normalizada.contains("transferiste com sucesso")

        val mensagemFalha =
            normalizada.contains("transacao sem sucesso")

        val pareceConfirmacao =
            normalizada.contains("deseja confirmar") ||
            normalizada.contains("pretende confirmar") ||
            normalizada.contains("confirma a transferencia") ||
            normalizada.contains("confirmar transferencia") ||
            normalizada.contains("confirme a transferencia") ||
            normalizada.contains("para confirmar")

        // Resultado final: não confundir confirmação com resultado.
        val resultadoFinal =
            mensagemSucesso ||
            mensagemFalha ||
            (
                passoAtual >= 5 &&
                temOk &&
                !temCampoEditavel &&
                !pareceConfirmacao
            )

        if (resultadoFinal && !resultadoJaTratado) {

            resultadoJaTratado = true
            cancelarTimers()

            val clicouOk = clicarBotaoOk(raiz, 0)

            if (mensagemSucesso) {

                val megas =
                    pedidoPrefs.getInt("megas", 0)

                val numero =
                    (pedidoPrefs.getString("numero", "") ?: "")
                        .trim()

                val assinatura = "$numero-$megas"

                val assinaturaAnterior =
                    preferencias.getString("ultima_assinatura", "")

                val horaAnterior =
                    preferencias.getLong("hora_ultima_assinatura", 0L)

                if (
                    assinatura != assinaturaAnterior ||
                    agora - horaAnterior >= 10_000L
                ) {
                    preferencias.edit()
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
                                "Sucesso confirmado, mas OK não acionado"
                            }
                        )
                        .apply()
                }

                encerrarExecucao("CONCLUIDO")

            } else {

                preferencias.edit()
                    .putString(
                        "ultimo_resultado",
                        "NAO_CONCLUIDO: $normalizada"
                    )
                    .putString(
                        "ultimo_estado_ussd",
                        if (mensagemFalha) {
                            "FALHOU"
                        } else {
                            "INCERTO"
                        }
                    )
                    .putString(
                        "ultimo_erro_ussd",
                        if (clicouOk) {
                            "Resultado sem confirmação de sucesso. OK acionado."
                        } else {
                            "Resultado sem confirmação de sucesso. OK não encontrado."
                        }
                    )
                    .apply()

                encerrarExecucao(
                    if (mensagemFalha) {
                        "FALHOU"
                    } else {
                        "RESULTADO_INCERTO"
                    }
                )
            }

            return
        }

        if (respostaTentadaNoPasso) return

        if (agora - ultimoEnvioMs < 700L) return

        val numero =
            (pedidoPrefs.getString("numero", "") ?: "").trim()

        val megas =
            pedidoPrefs.getInt("megas", 0)

        val resposta = resolverPassoAtual(
            normalizada,
            numero,
            megas
        ) ?: run {
            if (!verificacaoAtiva) iniciarTentativas()
            return
        }

        preencherEAguardarEnviar(resposta, leitura)
    }

    private fun resolverPassoAtual(
        textoNormalizado: String,
        numeroCliente: String,
        megas: Int
    ): String? {

        return when (passoAtual) {

            1 -> {
                if (
                    textoNormalizado.contains("servicos de internet") ||
                    textoNormalizado.contains("servico de internet")
                ) "7" else null
            }

            2 -> {
                if (
                    textoNormalizado.contains("transferir megas")
                ) "2" else null
            }

            3 -> {
                if (
                    textoNormalizado.contains("numero do recipiente") &&
                    numeroCliente.isNotBlank()
                ) numeroCliente else null
            }

            4 -> {
                if (
                    (
                        textoNormalizado.contains("saldo de dados") ||
                        textoNormalizado.contains("quantidade de mb") ||
                        textoNormalizado.contains("quantidade de megas")
                    ) &&
                    megas > 0
                ) megas.toString() else null
            }

            else -> null
        }
    }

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

    private fun preencherEAguardarEnviar(
        texto: String,
        leituraAtual: String
    ) {

        val raizAtual = rootInActiveWindow ?: return

        val campo = encontrarCampoEditavel(raizAtual, 0)

        if (campo == null) {
            preferencias.edit()
                .putString(
                    "ultimo_erro_ussd",
                    "Campo editável não encontrado"
                )
                .apply()
            return
        }

        // Bloqueia novas tentativas para esta mesma etapa.
        envioEmAndamento = true
        respostaTentadaNoPasso = true

        cancelarTimers()

        val passoDoEnvio = passoAtual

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

                // Impede que um envio antigo avance uma etapa nova.
                if (passoAtual != passoDoEnvio) {
                    return@postDelayed
                }

                val janela = rootInActiveWindow ?: return@postDelayed

                val clicou = clicarBotaoEnvio(janela, 0)

                if (clicou) {

                    val hora = System.currentTimeMillis()

                    ultimoEnvioMs = hora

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
                        "Resposta enviada: $texto | próximo passo=$passoAtual"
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

                    // Não repetir automaticamente o clique.
                    iniciarTentativas()
                }

            } finally {
                envioEmAndamento = false
            }

        }, ATRASO_ENVIAR_MS)
    }

    private fun iniciarTentativas() {

        handler.removeCallbacks(repetirLeituraRunnable)

        tentativasLeitura = 0
        verificacaoAtiva = true

        handler.postDelayed(
            repetirLeituraRunnable,
            INTERVALO_MS
        )
    }

    private fun cancelarTimers() {

        handler.removeCallbacks(repetirLeituraRunnable)

        verificacaoAtiva = false
        tentativasLeitura = 0
    }

    private fun finalizarPorTimeout() {

        if (!pedidoPrefs.getBoolean("ativo", false)) return

        val motivo =
            if (passoAtual >= 5) {
                "Tempo esgotado sem resultado final da operadora"
            } else {
                "Tempo esgotado aguardando passo $passoAtual"
            }

        preferencias.edit()
            .putString("ultimo_erro_ussd", motivo)
            .putString(
                "ultimo_estado_ussd",
                if (passoAtual >= 5) {
                    "INCERTO"
                } else {
                    "ENCERRADO_TIMEOUT"
                }
            )
            .apply()

        Log.d(TAG, motivo)

        encerrarExecucao(
            if (passoAtual >= 5) {
                "RESULTADO_INCERTO"
            } else {
                "TIMEOUT_20_TENTATIVAS"
            }
        )
    }

    private fun encerrarExecucao(motivo: String) {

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
        )

        Log.d(TAG, "Execução encerrada: $motivo")
    }

    private fun normalizarTexto(entrada: String): String {

        val semAcento = Normalizer.normalize(
            entrada.lowercase(),
            Normalizer.Form.NFD
        ).replace(
            Regex("\\p{InCombiningDiacriticalMarks}+"),
            ""
        )

        return semAcento
            .split(" ")
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .trim()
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

    private fun ehDialogoEscolhaSim(leitura: String): Boolean {

        val t = normalizarTexto(leitura)

        return t.contains("fazer chamadas com") ||
            t.contains("escolher sim") ||
            t.contains("selecionar sim") ||
            (t.contains("sim 1") && t.contains("sim 2"))
    }

    private fun selecionarCartaoSim(
        root: AccessibilityNodeInfo,
        simDesejado: Int
    ): Boolean {

        val rotulo = if (simDesejado == 2) "SIM 2" else "SIM 1"

        if (clicarPorTexto(root, rotulo, 0)) return true

        val clicaveis = mutableListOf<AccessibilityNodeInfo>()

        coletarClicaveis(root, 0, clicaveis)

        for (item in clicaveis) {

            val texto = coletarTextoDoNo(item).trim()

            if (
                simDesejado == 1 &&
                (
                    texto.startsWith("1") ||
                    texto.contains("SIM 1", true)
                )
            ) {
                if (item.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }

            if (
                simDesejado == 2 &&
                (
                    texto.startsWith("2") ||
                    texto.contains("SIM 2", true)
                )
            ) {
                if (item.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
        }

        return false
    }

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

        if (texto.contains(alvo, ignoreCase = true)) {
            if (clicarNoOuPai(node)) return true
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

            if (atual.isClickable && atual.isEnabled) {
                if (atual.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }

            atual = atual.parent
            passos++
        }

        return false
    }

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
                GestureDescription.StrokeDescription(path, 0L, 60L)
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

            if (achado != null) return achado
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

    override fun onInterrupt() {
    Log.e(TAG, "⚠️ ON_INTERRUPT: serviço interrompido pelo Android")

    cancelarTimers()
    handler.removeCallbacksAndMessages(null)
    envioEmAndamento = false
}

override fun onDestroy() {
    Log.e(TAG, "⚠️ ON_DESTROY: serviço destruído pelo Android")

    cancelarTimers()
    handler.removeCallbacksAndMessages(null)
    envioEmAndamento = false

    super.onDestroy()
}
}
