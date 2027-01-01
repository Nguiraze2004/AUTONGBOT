package com.nguiraze.net

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Base64
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SmsOperadoraReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "NGUIRAZE_SMS"
        private const val PREFS = "nguiraze_net_dados"
        private const val HISTORICO = "pag_historico"
        private const val TABELA = "tabela_pacotes"

        fun registrarTempoEnvio(prefs: android.content.SharedPreferences, segundos: Long) {
            if (segundos <= 0 || segundos > 600) return
            val atual = prefs.getString("ultimos_tempos_envio", "") ?: ""
            val lista = atual.split(",").mapNotNull { it.toLongOrNull() }.toMutableList()
            lista.add(segundos)
            if (lista.size > 10) lista.removeAt(0)
            prefs.edit().putString("ultimos_tempos_envio", lista.joinToString(",")).apply()
        }

        /**
         * Processa pedidos que ficaram retidos na Central quando todos os agentes estavam offline.
         */
        fun processarPedidosRetidosCentral(context: Context) {
            if (!AgentClusterManager.isCentral(context)) return

            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val bruta = prefs.getString("central_pedidos_pendentes", "") ?: ""
            if (bruta.isBlank()) return

            val lista = try {
                JSONArray(bruta)
            } catch (_: Exception) {
                return
            }
            if (lista.length() == 0) return

            val restantes = JSONArray()
            var houveDespacho = false

            for (i in 0 until lista.length()) {
                val item = lista.optJSONObject(i) ?: continue
                val ref = item.optString("referencia")
                val num = item.optString("numero")
                val mb = item.optInt("megas", 0)
                val nomeCliente = item.optString("nomeCliente", "")
                if (ref.isBlank() || num.length != 9 || mb <= 0) continue

                val enviado = despacharPedidoCentral(
                    context = context,
                    referencia = ref,
                    numeroCliente = num,
                    megas = mb,
                    nomeCliente = nomeCliente,
                    guardarSeOffline = false
                )
                if (enviado) {
                    houveDespacho = true
                } else {
                    restantes.put(item)
                }
            }

            if (houveDespacho) {
                prefs.edit()
                    .putString("central_pedidos_pendentes", restantes.toString())
                    .commit()
            }
        }

        /**
         * Seleciona o próximo agente na sequência da Central e envia pelo Firebase + canal reserva SMS.
         */
        fun despacharPedidoCentral(
            context: Context,
            referencia: String,
            numeroCliente: String,
            megas: Int,
            nomeCliente: String = "",
            guardarSeOffline: Boolean = true
        ): Boolean {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val syncPrefs = context.getSharedPreferences("nguiraze_sms_sync", Context.MODE_PRIVATE)

            val smsAtivo = prefs.getBoolean("pag_auto_enviar_b", false) ||
                syncPrefs.getBoolean("enviar_dados_auto", false)
            val netAtiva = InternetSyncManager.internetAtiva(context)

            if (!smsAtivo && !netAtiva) {
                Log.i(TAG, "Envio automático (SMS e Internet) desativado.")
                return false
            }

            if (megas <= 0 || numeroCliente.length != 9) {
                Log.e(TAG, "Número ou pacote inválido.")
                return false
            }

            val id = referencia.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
            if (id.isBlank()) {
                Log.e(TAG, "Referência inválida para criar ID.")
                return false
            }

            // Seleciona o agente segundo a sequência unidirecional e estado online/offline
            val agenteEscolhido = AgentClusterManager.selecionarAgenteParaPedido(
                context = context,
                permitirFallbackSmsOffline = smsAtivo && !netAtiva
            )

            if (agenteEscolhido == null) {
                Log.w(TAG, "Nenhum agente disponível/online no momento para $id. Pedido retido na Central.")
                if (guardarSeOffline) {
                    reterPedidoNaCentral(prefs, referencia, numeroCliente, megas, nomeCliente)
                }
                return false
            }

            val sim = prefs.getInt("sim_selecionado", 1).coerceIn(1, 2)
            var enviadoInternet = false
            var enviadoSms = false

            // 1. CANAL PRINCIPAL: INTERNET (Firebase) com agenteId e reserva atómica
            if (netAtiva) {
                InternetSyncManager.enviarPedidoParaAgenteInternet(
                    context = context,
                    id = id,
                    numeroCliente = numeroCliente,
                    nomeCliente = nomeCliente,
                    megas = megas,
                    simSugerido = sim,
                    agenteDestino = agenteEscolhido.agenteId
                )
                enviadoInternet = true
            }

            // 2. CANAL DE RESERVA: SMS direcionado ao telefone do agente escolhido (com o MESMO ID)
            if (smsAtivo) {
                val destinoBruto = agenteEscolhido.numeroSms.ifBlank {
                    syncPrefs.getString("numero_outro_telemovel", "") ?: ""
                }
                val digitos = destinoBruto.filter { it.isDigit() }
                val destino = if (digitos.length == 12 && digitos.startsWith("258")) {
                    digitos.removePrefix("258")
                } else {
                    digitos
                }

                if (
                    destino.length == 9 &&
                    context.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
                ) {
                    val comando = "NGSYNC|SEND|$id|$numeroCliente|$megas|$sim"
                    try {
                        val smsManager = context.getSystemService(SmsManager::class.java)
                        smsManager.sendTextMessage(destino, null, comando, null, null)

                        syncPrefs.edit()
                            .putInt("sms_total_enviados", syncPrefs.getInt("sms_total_enviados", 0) + 1)
                            .putLong("ultima_sync", System.currentTimeMillis())
                            .putBoolean("erro_sync", false)
                            .apply()

                        Log.i(TAG, "Pedido $id enviado por SMS reserva para ${agenteEscolhido.agenteId} ($destino)")
                        enviadoSms = true
                    } catch (e: Exception) {
                        syncPrefs.edit().putBoolean("erro_sync", true).apply()
                        Log.e(TAG, "Erro ao enviar SMS reserva para ${agenteEscolhido.agenteId}", e)
                    }
                }
            }

            if (enviadoInternet || enviadoSms) {
                prefs.edit().putLong("inicio_envio_$id", System.currentTimeMillis()).apply()
                AgentClusterManager.registarPedidoDespachado(context, agenteEscolhido.agenteId)
                return true
            }

            if (guardarSeOffline) {
                reterPedidoNaCentral(prefs, referencia, numeroCliente, megas, nomeCliente)
            }
            return false
        }

        private fun reterPedidoNaCentral(
            prefs: android.content.SharedPreferences,
            referencia: String,
            numeroCliente: String,
            megas: Int,
            nomeCliente: String
        ) {
            val bruta = prefs.getString("central_pedidos_pendentes", "") ?: ""
            val arr = try {
                if (bruta.isBlank()) JSONArray() else JSONArray(bruta)
            } catch (_: Exception) {
                JSONArray()
            }

            val jaRetido = (0 until arr.length()).any {
                arr.optJSONObject(it)?.optString("referencia") == referencia
            }
            if (!jaRetido) {
                arr.put(
                    JSONObject().apply {
                        put("referencia", referencia)
                        put("numero", numeroCliente)
                        put("nomeCliente", nomeCliente)
                        put("megas", megas)
                        put("criadoEm", System.currentTimeMillis())
                    }
                )
                prefs.edit().putString("central_pedidos_pendentes", arr.toString()).commit()
            }
        }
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

    private fun isRemetenteAutorizadoSync(context: Context, remetenteLimpo: String): Boolean {
        if (remetenteLimpo.length != 9) return false

        val syncPrefs = context.getSharedPreferences("nguiraze_sms_sync", Context.MODE_PRIVATE)
        val parceiroLegado = normalizarNumeroSync(syncPrefs.getString("numero_outro_telemovel", "") ?: "")
        if (parceiroLegado.isNotBlank() && remetenteLimpo == parceiroLegado) return true

        val agentes = AgentClusterManager.listarAgentes(context)
        return agentes.any { normalizarNumeroSync(it.numeroSms) == remetenteLimpo }
    }

    // ============================================================
    // NOTIFICAÇÕES DE SMS A CLIENTES E-MOLA
    // ============================================================

    private fun notificarSmsClienteEnviado(
        context: Context,
        numero: String,
        sucesso: Boolean
    ) {
        val canalId = "nguiraze_sms_clientes"
        val gestor = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(
                canalId,
                "SMS enviados a clientes",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            gestor.createNotificationChannel(canal)
        }

        val titulo = if (sucesso) {
            "SMS enviado ao cliente"
        } else {
            "Falha ao enviar SMS ao cliente"
        }

        val corpo = if (sucesso) {
            "Pedido de número Vodacom enviado para $numero."
        } else {
            "Não foi possível enviar o pedido de número para $numero."
        }

        val notificacao = NotificationCompat.Builder(context, canalId)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(titulo)
            .setContentText(corpo)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        gestor.notify((System.currentTimeMillis() % 10000).toInt() + 4000, notificacao)
    }

    private fun notificarRespostaCliente(
        context: Context,
        numeroPagador: String,
        numeroVodacom: String
    ) {
        val canalId = "nguiraze_sms_clientes"
        val gestor = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(
                canalId,
                "SMS enviados a clientes",
                NotificationManager.IMPORTANCE_HIGH
            )
            gestor.createNotificationChannel(canal)
        }

        val notificacao = NotificationCompat.Builder(context, canalId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Cliente respondeu")
            .setContentText("Cliente $numeroPagador respondeu com $numeroVodacom.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        gestor.notify((System.currentTimeMillis() % 10000).toInt() + 5000, notificacao)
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

        val remetente = normalizarNumeroSync(numeroRemetente)

        if (!isRemetenteAutorizadoSync(context, remetente)) {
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
    // ENFILEIRAR E ACORDAR SERVIÇO NO EXECUTOR
    // ============================================================

    private fun enfileirarEAcordarServico(
        context: Context,
        id: String,
        numeroCliente: String,
        megas: Int,
        origemRemota: String,
        nomeCliente: String = ""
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
                put("nomeCliente", nomeCliente)
            }
            fila.put(item)
        }

        // Escolha de SIM permanece local no executor (manual ou automático)
        prefs.edit()
            .putString("fila_pedidos", fila.toString())
            .commit()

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
    // SOLICITAR NÚMERO VODACOM AO CLIENTE E-MOLA
    // ENVIO EXCLUSIVO PELO SIM 1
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

        if (
            context.checkSelfPermission(Manifest.permission.SEND_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            prefs.edit()
                .putString("ultimo_sms_cliente_status", "ERRO: Sem permissão SEND_SMS")
                .apply()
            return
        }

        if (
            context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            prefs.edit()
                .putString("ultimo_sms_cliente_status", "ERRO: Sem permissão READ_PHONE_STATE")
                .apply()
            return
        }

        val destino = normalizarNumeroSync(numeroPagador)

        if (destino.length != 9) {
            prefs.edit()
                .putString("ultimo_sms_cliente_status", "ERRO: Número inválido")
                .apply()
            return
        }

        try {
            val subscriptionManager =
                context.getSystemService(
                    SubscriptionManager::class.java
                )

            val sim1 = subscriptionManager
                ?.activeSubscriptionInfoList
                ?.firstOrNull { it.simSlotIndex == 0 }

            if (sim1 == null) {
                prefs.edit()
                    .putString("ultimo_sms_cliente_status", "ERRO: SIM 1 não encontrado")
                    .apply()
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
                "✅️RECEBEMOS ${montante}MT - ${megas}MB.\n\n" +
                "Responda essa mensagem com o número Vodacom para receber megas\n" +
                "EXEMPLO: 85xxxxxxxx."

            val intentConfirmacao = Intent(
                context,
                SmsOperadoraReceiver::class.java
            ).apply {
                action = "com.nguiraze.net.SMS_CLIENTE_ENVIADO"
                putExtra("numero_pagador", destino)
                putExtra("montante", montante)
                putExtra("megas", megas)
            }

            val pendingIntent = PendingIntent.getBroadcast(
                context,
                System.currentTimeMillis().toInt(),
                intentConfirmacao,
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
            )

            prefs.edit()
                .putString("ultimo_sms_cliente_status", "A ENVIAR pelo SIM 1")
                .apply()

            val partes = smsManager.divideMessage(textoSms)
            if (partes.size > 1) {
                val intents = ArrayList<PendingIntent?>().apply {
                    add(pendingIntent)
                    repeat(partes.size - 1) { add(null) }
                }
                smsManager.sendMultipartTextMessage(
                    destino,
                    null,
                    partes,
                    intents,
                    null
                )
            } else {
                smsManager.sendTextMessage(
                    destino,
                    null,
                    textoSms,
                    pendingIntent,
                    null
                )
            }

            Log.i(TAG, "SMS de solicitação submetido pelo SIM 1 para $destino")

        } catch (e: Exception) {
            prefs.edit()
                .putString(
                    "ultimo_sms_cliente_status",
                    "FALHA: ${e.message}"
                )
                .apply()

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
            val montante = intent.getStringExtra("montante") ?: ""
            val megas = intent.getIntExtra("megas", 0)
            val sucesso = resultCode == Activity.RESULT_OK

            val status = if (sucesso) {
                "ENVIADO pelo SIM 1 para $numero"
            } else {
                "FALHA NO ENVIO (código $resultCode) para $numero"
            }

            val hora = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date())
            val infoPacote = if (montante.isNotBlank() && megas > 0) " (${montante}MT • ${megas}MB)" else ""
            val linhaLog = "$hora|$numero|${if (sucesso) "Enviado$infoPacote" else "Falhou ($resultCode)"}"

            val historicoSms = prefs.getString("historico_sms_clientes", "") ?: ""
            val novoHistorico = if (historicoSms.isBlank()) linhaLog else "$linhaLog\n$historicoSms"

            prefs.edit()
                .putString("ultimo_sms_cliente_status", status)
                .putString("historico_sms_clientes", novoHistorico)
                .apply()

            notificarSmsClienteEnviado(context, numero, sucesso)

            Log.i(TAG, status)
            return
        }

        if (
            intent.action !=
            Telephony.Sms.Intents.SMS_RECEIVED_ACTION
        ) {
            return
        }

        val mensagens =
            Telephony.Sms.Intents.getMessagesFromIntent(intent)

        val textoCompleto = mensagens.joinToString("") {
            it.messageBody ?: ""
        }.trim()

        if (textoCompleto.isBlank()) return

        // ========================================================
        // RECEBER COMANDOS ENTRE CELULARES (NGSYNC)
        // ========================================================

        if (textoCompleto.startsWith("NGSYNC|")) {
            val remetente = mensagens.firstOrNull()
                ?.originatingAddress ?: ""

            val syncPrefs = context.getSharedPreferences(
                "nguiraze_sms_sync",
                Context.MODE_PRIVATE
            )

            val remetenteLimpo = normalizarNumeroSync(remetente)

            if (
                !syncPrefs.getBoolean("receber_dados_auto", true) ||
                !isRemetenteAutorizadoSync(context, remetenteLimpo)
            ) {
                Log.w(TAG, "Comando NGSYNC de número não autorizado: $remetenteLimpo")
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
            if (vistos.size > 400) vistos.clear()
            vistos.add(chaveSync)
            prefs.edit().putStringSet("sync_ids_vistos", vistos).commit()

            if (acao == "SEND") {
                // Se vier o agente de destino na 7ª coluna, valida se pertence a este executor
                val agenteDestino = partes.getOrNull(6)?.trim() ?: ""
                if (agenteDestino.isNotBlank()) {
                    val meuAgente = AgentClusterManager.obterMeuAgenteId(context)
                    if (AgentClusterManager.normalizarAgenteId(agenteDestino) != meuAgente) {
                        Log.i(TAG, "SMS NGSYNC|SEND ignorado: destinado a $agenteDestino (sou $meuAgente)")
                        return
                    }
                }

                val numeroCliente = normalizarNumeroSync(partes[3])
                val megas = partes[4].trim().toIntOrNull() ?: 0
                val nomeCodificado = partes.getOrNull(7)?.trim() ?: ""
                val nomeCliente = if (nomeCodificado.isNotBlank()) {
                    try {
                        String(Base64.decode(nomeCodificado, Base64.DEFAULT), Charsets.UTF_8).trim()
                    } catch (_: Exception) {
                        ""
                    }
                } else {
                    ""
                }

                if (numeroCliente.length == 9 && megas > 0) {
                    enfileirarEAcordarServico(
                        context = context,
                        id = id,
                        numeroCliente = numeroCliente,
                        megas = megas,
                        origemRemota = remetenteLimpo,
                        nomeCliente = nomeCliente
                    )

                    mostrarNotificacaoPendente(context)

                    val avisoUi = Intent(FilaExecutorService.ACTION_ESTADO_ATUALIZADO).apply {
                        setPackage(context.packageName)
                    }
                    context.sendBroadcast(avisoUi)
                }
                return
            }

            if (acao == "STATUS") {
                val numero = normalizarNumeroSync(partes[3])
                val megas = partes[4].trim().toIntOrNull() ?: 0
                val codigoStatus = partes[5].trim().uppercase(Locale.ROOT)
                val agenteOrigem = AgentClusterManager.normalizarAgenteId(
                    partes.getOrNull(6)?.trim().orEmpty().ifBlank { "AGENTE_1" }
                )
                val simUsado = partes.getOrNull(7)?.trim()?.toIntOrNull()?.coerceIn(1, 2) ?: 1

                val vistStatus = (prefs.getStringSet("central_status_vistos", emptySet()) ?: emptySet()).toMutableSet()
                val chaveUnica = "CENTRAL_ST:$id:$codigoStatus"

                if (chaveUnica !in vistStatus && codigoStatus in listOf("CONCLUIDO", "FALHOU", "INCERTO")) {
                    val sucesso = codigoStatus == "CONCLUIDO"
                    AgentClusterManager.registarResultadoExecucao(context, agenteOrigem, sucesso)

                    if (sucesso) {
                        val inicioMs = prefs.getLong("inicio_envio_$id", 0L)
                        if (inicioMs > 0L) {
                            val segundosDecorridos = ((System.currentTimeMillis() - inicioMs) / 1000L).coerceAtLeast(1L)
                            registrarTempoEnvio(prefs, segundosDecorridos)
                            prefs.edit().remove("inicio_envio_$id").apply()
                        }
                    }

                    val statusLegivel = when (codigoStatus) {
                        "CONCLUIDO" -> "Entregue"
                        "INCERTO" -> "Incerto"
                        else -> "Falhou"
                    }
                    val valorEst = when {
                        megas <= 0 -> 0
                        megas == 100 -> 10
                        else -> ((megas / 100.0) * 10.0).toInt().coerceAtLeast(10)
                    }
                    val dataHora = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date())
                    val linhaHist = "$numero|$megas|$valorEst|$dataHora|$agenteOrigem • SIM $simUsado|$statusLegivel|$id|$agenteOrigem|SMS"
                    val histAtual = prefs.getString("historico_transferencias", "") ?: ""
                    val novoHist = if (histAtual.isBlank()) linhaHist else "$linhaHist\n$histAtual"

                    if (vistStatus.size > 500) vistStatus.clear()
                    vistStatus.add(chaveUnica)

                    prefs.edit()
                        .putString("historico_transferencias", novoHist)
                        .putStringSet("central_status_vistos", vistStatus)
                        .commit()
                }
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
                    val nomeClientePendente = dados.getOrNull(3) ?: ""

                    val enviado = despacharPedidoCentral(
                        context = context,
                        referencia = referenciaPendente,
                        numeroCliente = numeroRespondido,
                        megas = megasPendentes,
                        nomeCliente = nomeClientePendente
                    )

                    val hora = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date())
                    val linhaResposta = "$hora|$remetenteResposta|Cliente respondeu com $numeroRespondido"
                    val historicoSms = prefs.getString("historico_sms_clientes", "") ?: ""
                    val novoHistorico = if (historicoSms.isBlank()) linhaResposta else "$linhaResposta\n$historicoSms"

                    prefs.edit()
                        .remove(pendencia.key)
                        .putString(
                            "ultimo_sms_cliente_status",
                            if (enviado) "ENVIADO: Cliente respondeu com $numeroRespondido"
                            else "RETIDO NA CENTRAL: Cliente respondeu com $numeroRespondido"
                        )
                        .putString("historico_sms_clientes", novoHistorico)
                        .commit()

                    notificarRespostaCliente(
                        context = context,
                        numeroPagador = remetenteResposta,
                        numeroVodacom = numeroRespondido
                    )

                    // ========================================================
                    // ENVIAR CONFIRMAÇÃO SMS AO CLIENTE (1 SMS)
                    // ========================================================
                    val smsConfirmacao =
                        "Numero recebido! " +
                        "Vamos enviar ${megasPendentes}MB para $numeroRespondido. " +
                        "Para uma compra directa ponha o numero no conteudo da transacao nas proximas vezes"

                    try {
                        val smsManager = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                            context.getSystemService(SmsManager::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            SmsManager.getDefault()
                        }

                        smsManager.sendTextMessage(
                            remetenteResposta,
                            null,
                            smsConfirmacao,
                            null,
                            null
                        )

                        Log.i(TAG, "SMS de confirmacao enviada para $remetenteResposta")
                    } catch (e: Exception) {
                        Log.e(TAG, "Erro ao enviar confirmacao ao cliente: ${e.message}", e)
                    }

                    Log.i(
                        TAG,
                        "Resposta E-Mola associada: $referenciaPendente | Cliente respondeu com $numeroRespondido"
                    )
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
                pacoteEncontrado.toString(),
                pessoa.replace("|", " ").trim()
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
        // DESPACHAR PEDIDO PELA SEQUÊNCIA DA CENTRAL
        // ========================================================

        if (
            pacoteEncontrado != null &&
            numeroDestino.length == 9 &&
            (
                numeroDestino.startsWith("84") ||
                    numeroDestino.startsWith("85")
                )
        ) {
            val enviado = despacharPedidoCentral(
                context = context,
                referencia = referencia,
                numeroCliente = numeroDestino,
                megas = pacoteEncontrado,
                nomeCliente = pessoa
            )

            if (enviado) {
                Log.i(
                    TAG,
                    "Pedido encaminhado pela Central: $numeroDestino ($pessoa) - $pacoteEncontrado MB"
                )
            } else {
                Log.w(
                    TAG,
                    "Pagamento guardado e retido na Central até haver agente disponível."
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
