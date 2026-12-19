package com.nguiraze.net

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.util.Base64
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.app.PendingIntent
import android.telephony.SmsMessage

class SmsOperadoraReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "NGUIRAZE_SMS"
        private const val PREFS = "nguiraze_net_dados"
        private const val HISTORICO = "pag_historico"
        private const val TABELA = "tabela_pacotes"
    }

    // ============================================================
    // NORMALIZAR NÚMERO
    // ============================================================

    private fun normalizarNumeroSync(numero: String): String {
        val digitos = numero.filter { it.isDigit() }

        return when {
            digitos.length == 12 && digitos.startsWith("258") ->
                digitos.takeLast(9)

            digitos.length == 9 -> digitos

            else -> ""
        }
    }

    // ============================================================
    // RECEBER SINCRONIZAÇÃO DE PAGAMENTOS NGSYNC1
    // ============================================================

    private fun receberMensagemSync(
        context: Context,
        texto: String,
        numeroRemetente: String
    ) {
        val syncPrefs = context.getSharedPreferences(
            "nguiraze_sms_sync",
            Context.MODE_PRIVATE
        )

        if (!syncPrefs.getBoolean("receber_dados_auto", true)) {
            Log.i(TAG, "Receção automática desativada")
            return
        }

        val parceiro = normalizarNumeroSync(
            syncPrefs.getString("numero_outro_telemovel", "") ?: ""
        )

        val remetente = normalizarNumeroSync(numeroRemetente)

        if (parceiro.isBlank() || remetente != parceiro) {
            Log.w(TAG, "SMS de sincronização de número não autorizado")
            return
        }

        val partes = texto.split("|", limit = 5)

        if (partes.size != 5 || partes[0] != "NGSYNC1") {
            Log.w(TAG, "Formato de sincronização inválido")
            return
        }

        val id = partes[1]
        val indice = partes[2].toIntOrNull() ?: return
        val total = partes[3].toIntOrNull() ?: return
        val conteudo = partes[4]

        if (
            !id.matches(Regex("[A-Za-z0-9_-]{1,80}")) ||
            total !in 1..20 ||
            indice !in 1..total ||
            conteudo.isBlank()
        ) {
            Log.w(TAG, "Parte de sincronização inválida")
            return
        }

        val chaveBase = "sync_rx_$id"
        val chaveParte = "${chaveBase}_$indice"

        syncPrefs.edit()
            .putInt("${chaveBase}_total", total)
            .putString(chaveParte, conteudo)
            .commit()

        val recebido = (1..total).all { numero ->
            !syncPrefs.getString(
                "${chaveBase}_$numero",
                null
            ).isNullOrBlank()
        }

        if (!recebido) {
            Log.i(TAG, "Parte $indice de $total recebida")
            return
        }

        val payloadCodificado = (1..total).joinToString("") {
            syncPrefs.getString("${chaveBase}_$it", "") ?: ""
        }

        val dados = try {
            val bytes = Base64.decode(
                payloadCodificado,
                Base64.URL_SAFE or Base64.NO_WRAP
            )
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (e: Exception) {
            Log.e(TAG, "Erro ao descodificar sincronização", e)
            return
        }

        val idRegisto = dados.optString("id")
        val operador = dados.optString("operadora")
        val valor = dados.optString("valor")
        val pessoa = dados.optString("pessoa")

        val numeroCliente = normalizarNumeroSync(
            dados.optString("numeroCliente")
        )

        val referencia = dados.optString("referencia")
        val estado = dados.optString("estado").uppercase(Locale.ROOT)
        val dataHora = dados.optString("dataHora")

        val timestamp = dados.optLong(
            "timestamp",
            System.currentTimeMillis()
        )

        val numeroRemetentePagamento = normalizarNumeroSync(
            dados.optString("numeroRemetente")
        )

        if (
            idRegisto.isBlank() ||
            (operador != "M-Pesa" && operador != "E-Mola") ||
            valor.replace(",", ".").toDoubleOrNull() == null ||
            pessoa.isBlank() ||
            numeroCliente.isBlank() ||
            referencia.isBlank() ||
            estado !in listOf("PENDENTE", "CONFIRMADO", "RESOLVIDO")
        ) {
            Log.e(TAG, "Dados de pagamento incompletos ou inválidos")
            return
        }

        val smsSintetico = if (operador == "M-Pesa") {
            "Confirmado $referencia. Recebeste $valor MT de 258$numeroCliente - $pessoa aos $dataHora"
        } else {
            "ID Trans: $referencia. Recebeu $valor MT de $numeroRemetentePagamento, $pessoa as $dataHora Conteúdo: $numeroCliente"
        }

        val pessoaSegura = Base64.encodeToString(
            pessoa.toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )

        val smsSeguro = Base64.encodeToString(
            smsSintetico.toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )

        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

        val historico = prefs.getString(HISTORICO, "") ?: ""

        val registos = historico.lines()
            .filter { it.isNotBlank() }
            .toMutableList()

        val novo = listOf(
            timestamp.toString(),
            operador,
            valor,
            pessoaSegura,
            smsSeguro,
            estado,
            idRegisto
        ).joinToString("|")

        val indiceExistente = registos.indexOfFirst { linha ->
            linha.split("|").getOrNull(6) == idRegisto
        }

        if (indiceExistente >= 0) {
            registos[indiceExistente] = novo
        } else {
            registos.add(0, novo)
        }

        val guardado = prefs.edit()
            .putString(HISTORICO, registos.joinToString("\n"))
            .commit()

        if (!guardado) {
            Log.e(TAG, "Não foi possível guardar pagamento sincronizado")
            return
        }

        if (!syncPrefs.getBoolean("sync_recebido_$id", false)) {
            syncPrefs.edit()
                .putBoolean("sync_recebido_$id", true)
                .putInt(
                    "sms_total_recebidos",
                    syncPrefs.getInt("sms_total_recebidos", 0) + total
                )
                .putLong("ultima_sync", System.currentTimeMillis())
                .apply()
        }

        val limpar = syncPrefs.edit()
        (1..total).forEach {
            limpar.remove("${chaveBase}_$it")
        }
        limpar.remove("${chaveBase}_total")
        limpar.apply()

        Log.i(TAG, "Pagamento sincronizado: $idRegisto")
    }

    // ============================================================
    // NOTIFICAÇÃO DE PEDIDO PENDENTE
    // ============================================================

    private fun mostrarNotificacaoPendente(context: Context) {
        val canalId = "nguiraze_pedidos"

        val gestor = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(
                canalId,
                "Pedidos pendentes",
                NotificationManager.IMPORTANCE_HIGH
            )
            gestor.createNotificationChannel(canal)
        }

        val notificacao = NotificationCompat.Builder(
            context,
            canalId
        )
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle("NGUIRAZE NET")
            .setContentText("Tens pedidos à espera de execução.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        gestor.notify(3001, notificacao)
    }

    // ============================================================
    // ENFILEIRAR E ACORDAR SERVIÇO NO CELL B
    // ============================================================

    private fun enfileirarEAcordarServico(
        context: Context,
        id: String,
        numeroCliente: String,
        megas: Int,
        sim: Int?,
        origemRemota: String
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val filaBruta = prefs.getString("fila_pedidos", "") ?: ""

        val fila = try {
            if (filaBruta.isBlank()) JSONArray() else JSONArray(filaBruta)
        } catch (_: Exception) {
            JSONArray()
        }

        val jaExiste = (0 until fila.length()).any { i ->
            fila.optJSONObject(i)?.optString("id") == id
        }

        if (!jaExiste) {
            val hora = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            val item = JSONObject().apply {
                put("id", id)
                put("numero", numeroCliente)
                put("megas", megas)
                put("hora", hora)
                put("origemRemota", origemRemota)
            }
            fila.put(item)
        }

        val editor = prefs.edit().putString("fila_pedidos", fila.toString())
        if (sim != null) {
            editor.putInt("sim_selecionado", sim.coerceIn(1, 2))
        }
        editor.commit()

        val servico = Intent(context, FilaExecutorService::class.java).apply {
            action = FilaExecutorService.ACTION_PROCESSAR_FILA
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(servico)
            } else {
                context.startService(servico)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao iniciar FilaExecutorService ao receber NGSYNC|SEND", e)
        }
    }

    // ============================================================
    // ENVIAR PEDIDO PARA CELL B
    // ============================================================

    private fun enviarPedidoParaCellB(
        context: Context,
        referencia: String,
        numeroCliente: String,
        megas: Int
    ): Boolean {
        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

        val syncPrefs = context.getSharedPreferences(
            "nguiraze_sms_sync",
            Context.MODE_PRIVATE
        )

        val ativo =
            prefs.getBoolean("pag_auto_enviar_b", false) ||
                syncPrefs.getBoolean("enviar_dados_auto", false)

        if (!ativo) {
            Log.i(TAG, "Envio automático para Cell B desativado.")
            return false
        }

        val destinoBruto = syncPrefs.getString(
            "numero_outro_telemovel",
            ""
        ) ?: ""

        val digitos = destinoBruto.filter { it.isDigit() }

        val destino = if (
            digitos.length == 12 && digitos.startsWith("258")
        ) {
            digitos.removePrefix("258")
        } else {
            digitos
        }

        if (
            destino.length != 9 ||
            megas <= 0 ||
            numeroCliente.length != 9
        ) {
            Log.e(TAG, "Número ou pacote inválido.")
            return false
        }

        if (
            context.checkSelfPermission(Manifest.permission.SEND_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "Permissão SEND_SMS não concedida.")
            return false
        }

        val id = referencia.replace(
            Regex("[^A-Za-z0-9_-]"),
            "_"
        ).take(80)

        if (id.isBlank()) {
            Log.e(TAG, "Referência inválida para criar ID.")
            return false
        }

        val sim = prefs.getInt(
            "sim_selecionado",
            1
        ).coerceIn(1, 2)

        val comando = "NGSYNC|SEND|$id|$numeroCliente|$megas|$sim"

        return try {
            val smsManager = context.getSystemService(
                SmsManager::class.java
            )

            smsManager.sendTextMessage(
                destino,
                null,
                comando,
                null,
                null
            )

            syncPrefs.edit()
                .putInt(
                    "sms_total_enviados",
                    syncPrefs.getInt("sms_total_enviados", 0) + 1
                )
                .putLong("ultima_sync", System.currentTimeMillis())
                .putBoolean("erro_sync", false)
                .apply()

            Log.i(TAG, "Pedido enviado para Cell B: $comando")
            true
        } catch (e: Exception) {
            syncPrefs.edit()
                .putBoolean("erro_sync", true)
                .apply()

            Log.e(TAG, "Erro ao enviar pedido para Cell B.", e)
            false
        }
    }

    
private fun guardarHistoricoSms(
    context: Context,
    id: String,
    numero: String,
    sim: String,
    estado: String,
    detalhe: String = ""
) {
    val prefs = context.getSharedPreferences(
        "nguiraze_net_dados",
        Context.MODE_PRIVATE
    )

    val chave = "sms_cliente_historico"

    val historico = try {
        JSONArray(prefs.getString(chave, "[]") ?: "[]")
    } catch (_: Exception) {
        JSONArray()
    }

    val novo = JSONObject().apply {
        put("id", id)
        put("numero", numero)
        put("sim", sim)
        put("estado", estado)
        put("detalhe", detalhe)
        put("data", System.currentTimeMillis())
    }

    // Evitar registos duplicados do mesmo envio.
    val atualizado = JSONArray()
    for (i in 0 until historico.length()) {
        val item = historico.optJSONObject(i) ?: continue
        if (item.optString("id") != id) {
            atualizado.put(item)
        }
    }

    atualizado.put(0, novo)

    // Guardar apenas os últimos 50 envios.
    val limitado = JSONArray()
    for (i in 0 until minOf(50, atualizado.length())) {
        limitado.put(atualizado.getJSONObject(i))
    }

    prefs.edit()
        .putString(chave, limitado.toString())
        .apply()
}

private fun atualizarEstadoHistoricoSms(
    context: Context,
    id: String,
    estado: String,
    detalhe: String = ""
) {
    val prefs = context.getSharedPreferences(
        "nguiraze_net_dados",
        Context.MODE_PRIVATE
    )

    val chave = "sms_cliente_historico"

    val historico = try {
        JSONArray(prefs.getString(chave, "[]") ?: "[]")
    } catch (_: Exception) {
        JSONArray()
    }

    for (i in 0 until historico.length()) {
        val item = historico.optJSONObject(i) ?: continue

        if (item.optString("id") == id) {
            item.put("estado", estado)
            item.put("detalhe", detalhe)
            item.put("data", System.currentTimeMillis())
            break
        }
    }

    prefs.edit()
        .putString(chave, historico.toString())
        .apply()
}


// ============================================================
// SOLICITAR NÚMERO VODACOM AO CLIENTE E-MOLA
// ENVIO EXCLUSIVO PELO SIM 1
// COM HISTÓRICO DE SMS
// ============================================================

@Suppress("MissingPermission")
private fun solicitarNumeroVodacom(
    context: Context,
    numeroPagador: String,
    montante: String,
    megas: Int
) {
    val prefs = context.getSharedPreferences(
        PREFS,
        Context.MODE_PRIVATE
    )

    val idSms = System.currentTimeMillis().toString()
    val destino = normalizarNumeroSync(numeroPagador)

    if (
        context.checkSelfPermission(Manifest.permission.SEND_SMS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        val erro = "ERRO: Sem permissão SEND_SMS"

        prefs.edit()
            .putString("ultimo_sms_cliente_status", erro)
            .apply()

        guardarHistoricoSms(
            context, idSms, destino, "SIM 1", "FALHOU", erro
        )
        return
    }

    if (
        context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        val erro = "ERRO: Sem permissão READ_PHONE_STATE"

        prefs.edit()
            .putString("ultimo_sms_cliente_status", erro)
            .apply()

        guardarHistoricoSms(
            context, idSms, destino, "SIM 1", "FALHOU", erro
        )
        return
    }

    if (destino.length != 9) {
        val erro = "ERRO: Número inválido"

        prefs.edit()
            .putString("ultimo_sms_cliente_status", erro)
            .apply()

        guardarHistoricoSms(
            context, idSms, destino, "SIM 1", "FALHOU", erro
        )
        return
    }

    try {
        val subscriptionManager =
            context.getSystemService(
                android.telephony.SubscriptionManager::class.java
            )

        val sim1 = subscriptionManager
            ?.activeSubscriptionInfoList
            ?.firstOrNull { it.simSlotIndex == 0 }

        if (sim1 == null) {
            val erro = "ERRO: SIM 1 não encontrado"

            prefs.edit()
                .putString("ultimo_sms_cliente_status", erro)
                .apply()

            guardarHistoricoSms(
                context, idSms, destino, "SIM 1", "FALHOU", erro
            )
            return
        }

        val smsManager = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        ) {
            context.getSystemService(SmsManager::class.java)
                .createForSubscriptionId(sim1.subscriptionId)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getSmsManagerForSubscriptionId(
                sim1.subscriptionId
            )
        }

        val textoSms =
            "✅ Recebemos ${montante}MT na NGUIRAZE NET!\n\n" +
            "Pacote: ${megas}MB.\n\n" +
            "👉 Responde apenas com o número Vodacom que vai receber os megas (Ex: 84XXXXXXXX)."

        // Dividir mensagem automaticamente, se necessário.
        val partes = smsManager.divideMessage(textoSms)


        val confirmacoes = ArrayList<android.app.PendingIntent>()
        val confirmacoesEntrega = ArrayList<android.app.PendingIntent>()

        for (i in partes.indices) {
            val intentConfirmacao = Intent(
                context,
                SmsOperadoraReceiver::class.java
            ).apply {
                action = "com.nguiraze.net.SMS_CLIENTE_ENVIADO"
                putExtra("numero_pagador", destino)
                putExtra("sms_id", idSms)
                putExtra("sms_parte", i)
                putExtra("sms_total_partes", partes.size)
            }

            val pendingIntent =
                android.app.PendingIntent.getBroadcast(
                    context,
                    idSms.hashCode() + i,
                    intentConfirmacao,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                        android.app.PendingIntent.FLAG_IMMUTABLE
                )

            confirmacoes.add(pendingIntent)

            // CONFIRMAÇÃO DE ENTREGA
            val intentEntrega = Intent(
                context,
                SmsOperadoraReceiver::class.java
            ).apply {
                action = "com.nguiraze.net.SMS_CLIENTE_ENTREGUE"
                putExtra("numero_pagador", destino)
                putExtra("sms_id", idSms)
                putExtra("sms_parte", i)
                putExtra("sms_total_partes", partes.size)
            }

            val pendingEntrega =
                android.app.PendingIntent.getBroadcast(
                    context,
                    idSms.hashCode() + 10000 + i,
                    intentEntrega,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                        android.app.PendingIntent.FLAG_IMMUTABLE
                )

            confirmacoesEntrega.add(pendingEntrega)
        }

        guardarHistoricoSms(
            context,
            idSms,
            destino,
            "SIM 1",
            "A ENVIAR",
            "Aguardando confirmação do envio."
        )

        prefs.edit()
            .putString(
                "ultimo_sms_cliente_status",
                "A ENVIAR pelo SIM 1"
            )
            .apply()

        smsManager.sendMultipartTextMessage(
            destino,
            null,
            partes,
            confirmacoes,
            confirmacoesEntrega
        )

        Log.i(
            TAG,
            "SMS submetido pelo SIM 1 para $destino. ID: $idSms"
        )

    } catch (e: Exception) {
        val erro = "FALHA: ${e.message ?: "Erro desconhecido"}"

        prefs.edit()
            .putString("ultimo_sms_cliente_status", erro)
            .apply()

        atualizarEstadoHistoricoSms(
            context,
            idSms,
            "FALHOU",
            erro
        )

        Log.e(TAG, "Erro ao enviar SMS pelo SIM 1", e)
    }
}


   // ============================================================
    // RECEBER SMS
    // ============================================================

    override fun onReceive(
    context: Context,
    intent: Intent
    ) {
    val prefs = context.getSharedPreferences(
        PREFS,
        Context.MODE_PRIVATE
    )

    // CONFIRMAR ENVIO DO SMS AO CLIENTE
    
if (intent.action == "com.nguiraze.net.SMS_CLIENTE_ENVIADO") {

    val numero = intent.getStringExtra("numero_pagador") ?: ""
    val idSms = intent.getStringExtra("sms_id") ?: ""
    val parte = intent.getIntExtra("sms_parte", 0)
    val totalPartes = intent.getIntExtra("sms_total_partes", 1)

    val sucesso =
        resultCode == android.app.Activity.RESULT_OK

    // Compatibilidade com confirmações antigas.
    if (idSms.isBlank()) {
        val status = if (sucesso) {
            "ENVIADO pelo SIM 1 para $numero"
        } else {
            "FALHA NO ENVIO (código $resultCode) para $numero"
        }

        prefs.edit()
            .putString("ultimo_sms_cliente_status", status)
            .apply()

        Log.i(TAG, status)
        return
    }

    val chavePartes = "sms_cliente_partes_$idSms"

    val estados = try {
        val guardado = prefs.getString(chavePartes, null)

        if (guardado != null) {
            JSONArray(guardado)
        } else {
            JSONArray().apply {
                repeat(totalPartes) {
                    put("PENDENTE")
                }
            }
        }
    } catch (_: Exception) {
        JSONArray().apply {
            repeat(totalPartes) {
                put("PENDENTE")
            }
        }
    }

    if (parte in 0 until estados.length()) {
        estados.put(
            parte,
            if (sucesso) "ENVIADO" else "FALHOU"
        )
    }

    var enviados = 0
    var falhados = 0
    var pendentes = 0

    for (i in 0 until estados.length()) {
        when (estados.optString(i)) {
            "ENVIADO" -> enviados++
            "FALHOU" -> falhados++
            else -> pendentes++
        }
    }

    val estadoFinal: String
    val detalhe: String

    if (pendentes == 0 && falhados == 0) {
        estadoFinal = "ENVIADO"
        detalhe = "Todas as $totalPartes partes foram enviadas pelo SIM 1."
    } else if (pendentes == 0 && falhados > 0) {
        estadoFinal = "FALHOU"
        detalhe = "$falhados parte(s) falharam; $enviados enviada(s)."
    } else {
        estadoFinal = "A ENVIAR"
        detalhe = "$enviados/$totalPartes enviadas; $falhados falharam."
    }

    if (pendentes > 0) {
        prefs.edit()
            .putString(chavePartes, estados.toString())
            .apply()
    } else {
        prefs.edit()
            .remove(chavePartes)
            .apply()
    }

    atualizarEstadoHistoricoSms(
        context,
        idSms,
        estadoFinal,
        detalhe
    )

    prefs.edit()
        .putString(
            "ultimo_sms_cliente_status",
            "$estadoFinal para $numero — $detalhe"
        )
        .apply()

    Log.i(TAG, "SMS $idSms: $estadoFinal — $detalhe")
    return
}

        // ========================================================
        // CONFIRMAR RELATÓRIO DE ENTREGA
        // ========================================================

        if (intent.action == "com.nguiraze.net.SMS_CLIENTE_ENTREGUE") {
            val numero = intent.getStringExtra("numero_pagador") ?: ""
            val idSms = intent.getStringExtra("sms_id") ?: ""
            val parte = intent.getIntExtra("sms_parte", 0)
            val total = intent.getIntExtra("sms_total_partes", 1)

            if (idSms.isNotBlank()) {
                atualizarEstadoHistoricoSms(
                    context,
                    idSms,
                    "RELATÓRIO RECEBIDO",
                    "Relatório recebido para a parte ${parte + 1}/$total. A entrega ainda não foi confirmada."
                )
            }

            Log.i(TAG, "Relatório de entrega recebido para $numero")
            return
        }

        // ========================================================
        // IDENTIFICAR SMS RECEBIDOS
        // ========================================================

        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            return
        }

        val mensagens = Telephony.Sms.Intents.getMessagesFromIntent(intent)

        if (mensagens.isEmpty()) {
            Log.w(TAG, "SMS recebido sem conteúdo")
            return
        }

        val textoCompleto = mensagens.joinToString("") {
            it.messageBody ?: ""
        }

        val originatingAddress =
            mensagens.firstOrNull()?.originatingAddress ?: ""

        if (textoCompleto.isBlank()) {
            Log.w(TAG, "Mensagem SMS vazia")
            return
        }

        Log.i(TAG, "SMS recebido de $originatingAddress")
        // ========================================================
        // RECEBER COMANDOS ENTRE CELULARES
        // ========================================================

        if (textoCompleto.startsWith("NGSYNC|")) {
            val remetente = mensagens.firstOrNull()
                ?.originatingAddress ?: ""

            val syncPrefs = context.getSharedPreferences(
                "nguiraze_sms_sync",
                Context.MODE_PRIVATE
            )

            val parceiro = normalizarNumeroSync(
                syncPrefs.getString(
                    "numero_outro_telemovel",
                    ""
                ) ?: ""
            )

            val remetenteLimpo = normalizarNumeroSync(remetente)

            if (
                !syncPrefs.getBoolean("receber_dados_auto", true) ||
                parceiro.isBlank() ||
                remetenteLimpo != parceiro
            ) {
                Log.w(TAG, "Comando NGSYNC de número não autorizado")
                return
            }

            val partes = textoCompleto.split("|")

            if (partes.size < 6) {
                Log.w(TAG, "Comando NGSYNC incompleto")
                return
            }

            val acao = partes[1].uppercase(Locale.ROOT)
            val id = partes[2].trim()

            if (
                !id.matches(Regex("[A-Za-z0-9_-]{1,80}")) ||
                acao !in listOf("SEND", "STATUS")
            ) {
                Log.w(TAG, "Comando NGSYNC inválido")
                return
            }

            val chaveSync = "$acao:$id"
            val vistos = (prefs.getStringSet("sync_ids_vistos", emptySet()) ?: emptySet()).toMutableSet()
            if (chaveSync in vistos) {
                Log.i(TAG, "Comando NGSYNC duplicado ignorado: $chaveSync")
                return
            }
            if (vistos.size > 300) vistos.clear()
            vistos.add(chaveSync)
            prefs.edit().putStringSet("sync_ids_vistos", vistos).commit()

            if (acao == "SEND") {
                val numeroCliente = normalizarNumeroSync(partes[3])
                val megas = partes[4].trim().toIntOrNull() ?: 0
                val sim = partes[5].trim().toIntOrNull()?.coerceIn(1, 2)

                if (numeroCliente.length == 9 && megas > 0) {
                    enfileirarEAcordarServico(
                        context = context,
                        id = id,
                        numeroCliente = numeroCliente,
                        megas = megas,
                        sim = sim,
                        origemRemota = remetenteLimpo
                    )

                    mostrarNotificacaoPendente(context)

                    val avisoUi = Intent(FilaExecutorService.ACTION_ESTADO_ATUALIZADO).apply {
                        setPackage(context.packageName)
                    }
                    context.sendBroadcast(avisoUi)
                }
                return
            }

            val pendentes = prefs.getString(
                "ngsync_pendentes_sms",
                ""
            ) ?: ""

            val novaLinha = "$remetenteLimpo::$textoCompleto"

            val atualizado = if (pendentes.isBlank()) {
                novaLinha
            } else {
                "$pendentes\n$novaLinha"
            }

            val guardado = prefs.edit()
                .putString("ngsync_pendentes_sms", atualizado)
                .commit()

            if (guardado) {
                Log.i(
                    TAG,
                    "Comando NGSYNC recebido e guardado: $acao"
                )

                val aviso = Intent(
                    "com.nguiraze.net.NOVO_PEDIDO_SMS"
                )
                aviso.setPackage(context.packageName)
                context.sendBroadcast(aviso)
            } else {
                Log.e(TAG, "Erro ao guardar comando NGSYNC")
            }

            return
        }

        
        // ========================================================
        // CONFIRMAR RELATÓRIO DE ENTREGA
        // ========================================================

        if (intent.action == "com.nguiraze.net.SMS_CLIENTE_ENTREGUE") {
            val numero = intent.getStringExtra("numero_pagador") ?: ""
            val idSms = intent.getStringExtra("sms_id") ?: ""
            val parte = intent.getIntExtra("sms_parte", 0)
            val total = intent.getIntExtra("sms_total_partes", 1)

            if (idSms.isNotBlank()) {
                atualizarEstadoHistoricoSms(
                    context,
                    idSms,
                    "RELATÓRIO RECEBIDO",
                    "A operadora enviou um relatório para a parte ${parte + 1}/$total. A entrega ainda não foi confirmada."
                )

                Log.i(TAG, "Relatório de entrega recebido para $numero")
            }

            return
        }

        // ========================================================
        // IDENTIFICAR E REUNIR SMS RECEBIDOS
        // ========================================================

        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            return
        }

        val mensagens = Telephony.Sms.Intents.getMessagesFromIntent(intent)

        if (mensagens.isEmpty()) {
            Log.w(TAG, "SMS recebido sem conteúdo")
            return
        }

        val textoCompleto = mensagens.joinToString("") {
            it.messageBody ?: ""
        }

        val originatingAddress =
            mensagens.firstOrNull()?.originatingAddress ?: ""

        if (textoCompleto.isBlank()) {
            Log.w(TAG, "Mensagem SMS vazia")
            return
        }

        Log.i(TAG, "SMS recebido de $originatingAddress")

        // ========================================================
        // RECEBER SINCRONIZAÇÃO DE PAGAMENTOS
        // ========================================================

        if (textoCompleto.startsWith("NGSYNC1|")) {
            val remetente = mensagens.firstOrNull()
                ?.originatingAddress ?: ""

            receberMensagemSync(
                context,
                textoCompleto,
                remetente
            )

            return
        }
// ========================================================
// RECEBER NÚMERO VODACOM DO CLIENTE E-MOLA
// ========================================================

val remetenteResposta = normalizarNumeroSync(
    mensagens.firstOrNull()?.originatingAddress ?: ""
)

val numeroRespondido = Regex(
    """(?:258)?(?:84|85)\d{7}"""
).find(textoCompleto.filter { it.isDigit() })
    ?.value
    ?.let { normalizarNumeroSync(it) }
    ?: ""

if (
    remetenteResposta.isNotBlank() &&
    numeroRespondido.length == 9
) {
    val pendencia = prefs.all.entries.firstOrNull { entrada ->
        entrada.key.startsWith("emola_pendente_") &&
            entrada.value is String &&
            (entrada.value as String)
                .split("|")
                .firstOrNull()
                ?.let { normalizarNumeroSync(it) } == remetenteResposta
    }

    if (pendencia != null) {
        val referenciaPendente = pendencia.key
            .removePrefix("emola_pendente_")

        val dados = (pendencia.value as String).split("|")

        val megasPendentes = dados.getOrNull(2)?.toIntOrNull() ?: 0

        if (megasPendentes > 0) {
            val enviado = enviarPedidoParaCellB(
                context = context,
                referencia = referenciaPendente,
                numeroCliente = numeroRespondido,
                megas = megasPendentes
            )

            if (enviado) {
                prefs.edit()
                    .remove(pendencia.key)
                    .commit()

                Log.i(
                    TAG,
                    "Resposta E-Mola associada: $referenciaPendente | $numeroRespondido"
                )
            } else {
                Log.e(
                    TAG,
                    "Falha ao encaminhar resposta E-Mola."
                )
            }
        }

        return
    }
}

        // ========================================================
        // IDENTIFICAR PAGAMENTO
        // ========================================================

        var operadora = ""
        var montante = ""
        var pessoa = ""
        var referencia = ""
        var numeroDestino = ""
        var numeroPagador = ""

        val mpesa = Regex(
            """Confirmado\s+([A-Z0-9]+)\.\s*Recebeste\s+([\d.,]+)\s*MT\s+de\s+(258(?:84|85)\d{7})\s*-\s*(.+?)\s+aos\s+\d{1,2}/\d{1,2}/\d{2,4}""",
            RegexOption.IGNORE_CASE
        ).find(textoCompleto)

        val emola = Regex(
            """ID\s+Trans:\s*([A-Z0-9.]+)\.\s*Recebeu\s+([\d.,]+)\s*MT\s+de\s+(\d{9})\s*,\s*(.+?)\s+as\s+\d{2}:\d{2}:\d{2}""",
            RegexOption.IGNORE_CASE
        ).find(textoCompleto)

        if (mpesa != null) {
            operadora = "M-Pesa"
            referencia = mpesa.groupValues[1].trim()
            montante = mpesa.groupValues[2].replace(",", ".")
            pessoa = mpesa.groupValues[4].trim()
            numeroDestino = mpesa.groupValues[3].removePrefix("258")
        } else if (emola != null) {
            operadora = "E-Mola"
            referencia = emola.groupValues[1].trim()
            montante = emola.groupValues[2].replace(",", ".")
            pessoa = emola.groupValues[4].trim()
            numeroPagador = emola.groupValues[3].trim()

            val conteudo = Regex(
                """Conte[uú]do\s*:\s*(.*?)(?:\.?\s*(?:O seu novo saldo|Em caso de duvida|$))""",
                RegexOption.IGNORE_CASE
            ).find(textoCompleto)?.groupValues?.get(1) ?: ""

            val candidatos = Regex(
                """(?:258)?(?:84|85|86|87)[\d\s+\-().]{7,}"""
            )
                .findAll(conteudo)
                .mapNotNull { resultado ->
                    val digitos = resultado.value.filter { it.isDigit() }
                    val numero = when {
                        digitos.length == 12 && digitos.startsWith("258") ->
                            digitos.removePrefix("258")
                        digitos.length == 9 ->
                            digitos
                        else -> null
                    }
                    numero?.takeIf {
                        it.length == 9 &&
                            (
                                it.startsWith("84") ||
                                    it.startsWith("85") ||
                                    it.startsWith("86") ||
                                    it.startsWith("87")
                                )
                    }
                }
                .distinct()
                .toList()

            numeroDestino = if (candidatos.size == 1) {
    candidatos.first()
} else {
    ""
      }
            
        } else {
            Log.w(TAG, "SMS não reconhecido")
            return
        }

        // ========================================================
        // VALIDAR VALOR
        // ========================================================

        val valor = montante.toDoubleOrNull()

        if (valor == null || valor <= 0) {
            Log.w(TAG, "Valor inválido: $montante")
            return
        }

        // ========================================================
        // CONSULTAR TABELA DE PREÇOS
        // ========================================================

        val dadosTabela = prefs.getString(TABELA, "") ?: ""

        val precoInteiro = try {
            val decimal = montante.toBigDecimalOrNull()
            if (
                decimal != null &&
                decimal.stripTrailingZeros().scale() <= 0
            ) {
                decimal.intValueExact()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }

        val pacoteEncontrado = if (precoInteiro != null) {
            dadosTabela.split(";").firstNotNullOfOrNull { item ->
                val partes = item.split(":")
                if (partes.size != 2) {
                    null
                } else {
                    val preco = partes[0].toIntOrNull()
                    val mb = partes[1].toIntOrNull()
                    if (
                        preco == precoInteiro &&
                        mb != null &&
                        mb > 0
                    ) {
                        mb
                    } else {
                        null
                    }
                }
            }
        } else {
            null
        }

        // ========================================================
        // VERIFICAR REFERÊNCIA DUPLICADA
        // ========================================================

        val historico = prefs.getString(HISTORICO, "") ?: ""

        val duplicado = if (referencia.isNotBlank()) {
            historico.lines().any { linha ->
                val partes = linha.split("|")
                val referenciaAntiga = partes.getOrNull(6) ?: ""
                if (referenciaAntiga == referencia) {
                    true
                } else {
                    val textoAntigo = try {
                        val codificado = partes.getOrNull(4) ?: ""
                        String(
                            Base64.decode(codificado, Base64.DEFAULT),
                            Charsets.UTF_8
                        )
                    } catch (_: Exception) {
                        ""
                    }
                    textoAntigo.contains(referencia, ignoreCase = true)
                }
            }
        } else {
            false
        }

        if (duplicado) {
            Log.i(TAG, "Pagamento duplicado: $referencia")
            return
        }

        // ========================================================
        // PREPARAR DADOS PARA HISTÓRICO
        // ========================================================

        val textoSeguro = Base64.encodeToString(
            textoCompleto.toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )

        val pessoaSegura = Base64.encodeToString(
            pessoa.toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )

        val estado = if (pacoteEncontrado == null) {
            "RESOLVIDO"
        } else {
            "PENDENTE"
        }

        // ========================================================
        // GUARDAR PAGAMENTO
        // ========================================================

        val novo = listOf(
            System.currentTimeMillis().toString(),
            operadora,
            montante,
            pessoaSegura,
            textoSeguro,
            estado,
            referencia
        ).joinToString("|")

        val atualizado = if (historico.isBlank()) {
            novo
        } else {
            "$novo\n$historico"
        }

        val guardado = prefs.edit()
            .putString(HISTORICO, atualizado)
            .commit()

        if (!guardado) {
            Log.e(TAG, "Erro ao guardar pagamento no histórico.")
            return
        }
      // ========================================================
      // GUARDAR E-MOLA À ESPERA DO NÚMERO VODACOM
      // ========================================================

if (
    operadora == "E-Mola" &&
    numeroDestino.isBlank() &&
    numeroPagador.isNotBlank() &&
    pacoteEncontrado != null
) {
    val chavePendente = "emola_pendente_$referencia"

    val dadosPendente = listOf(
        numeroPagador,
        montante,
        pacoteEncontrado.toString()
    ).joinToString("|")

    val pendenteGuardado = prefs.edit()
        .putString(chavePendente, dadosPendente)
        .commit()

    if (pendenteGuardado) {

    Log.i(TAG, "A ENVIAR SMS PARA: $numeroPagador")

    solicitarNumeroVodacom(
    context = context,
    numeroPagador = numeroPagador,
    montante = montante,
    megas = pacoteEncontrado
)

        Log.i(TAG, "E-Mola pendente: $referencia")
    } else {
        Log.e(TAG, "Erro ao guardar E-Mola pendente.")
    }
}

        Log.i(
            TAG,
            """
            PAGAMENTO REGISTADO
            Operadora: $operadora
            Valor: $montante MT
            Remetente: $pessoa
            Número: ${numeroDestino.ifBlank { "Não identificado" }}
            Pacote: ${pacoteEncontrado ?: "Não encontrado"} MB
            Referência: $referencia
            Estado: $estado
            """.trimIndent()
        )

        // ========================================================
        // ENVIAR PEDIDO AUTOMATICAMENTE PARA CELL B
        // ========================================================

        if (
            pacoteEncontrado != null &&
            numeroDestino.length == 9 &&
            (
                numeroDestino.startsWith("84") ||
                    numeroDestino.startsWith("85")
                )
        ) {
            val enviado = enviarPedidoParaCellB(
                context = context,
                referencia = referencia,
                numeroCliente = numeroDestino,
                megas = pacoteEncontrado
            )

            if (enviado) {
                Log.i(
                    TAG,
                    "Pedido encaminhado para Cell B: $numeroDestino - $pacoteEncontrado MB"
                )
            } else {
                Log.e(
                    TAG,
                    "Pagamento guardado, mas o envio para Cell B falhou."
                )
            }
        } else {
            Log.w(
                TAG,
                "Pagamento guardado, mas não enviado: número ou pacote inválido."
            )
        }
    }
}
