
package com.nguiraze.net

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Base64
import android.util.Log

class SmsOperadoraReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "NGUIRAZE_SMS"
        private const val PREFS = "nguiraze_net_dados"
        private const val HISTORICO = "pag_historico"
    }

    override fun onReceive(context: Context, intent: Intent) {

        Log.i(TAG, "Receptor activado: ${intent.action}")

        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            Log.w(TAG, "Acao diferente de SMS_RECEIVED")
            return
        }

        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

        val mensagens = Telephony.Sms.Intents.getMessagesFromIntent(intent)

        Log.i(TAG, "Partes de SMS recebidas: ${mensagens.size}")

        // Juntar partes caso o SMS tenha sido dividido
        val textoCompleto = mensagens.joinToString("") {
            it.messageBody ?: ""
        }.trim()

        if (textoCompleto.isBlank()) {
            Log.w(TAG, "SMS vazio")
            return
        }

        Log.i(TAG, "Texto recebido: $textoCompleto")

        var operadora = ""
        var montante = ""
        var pessoa = ""
        var referencia = ""

        // RECONHECER M-PESA
        val mpesa = Regex(
            """Confirmado\s+([A-Z0-9]+)\.\s*Recebeste\s+([\d.,]+)\s*MT\s+de\s+(258\d{9}|\d{9})\s*-\s*(.+?)\s+as\s+\d{1,2}:\d{2}""",
            RegexOption.IGNORE_CASE
        ).find(textoCompleto)

        // RECONHECER E-MOLA
        val emola = Regex(
            """ID\s+Trans:\s*([A-Z0-9.]+)\.\s*Recebeu\s+([\d.,]+)\s*MT\s+de\s+(\d{9})\s*,\s*(.+?)\s+as\s+\d{2}:\d{2}:\d{2}""",
            RegexOption.IGNORE_CASE
        ).find(textoCompleto)

        if (mpesa != null) {

            operadora = "M-Pesa"
            referencia = mpesa.groupValues[1].trim()
            montante = mpesa.groupValues[2].replace(",", ".")
            pessoa = mpesa.groupValues[4].trim()

        } else if (emola != null) {

            operadora = "E-Mola"
            referencia = emola.groupValues[1].trim()
            montante = emola.groupValues[2].replace(",", ".")
            pessoa = emola.groupValues[4].trim()

        } else {

            Log.w(TAG, "SMS recebido, mas formato nao reconhecido")
            return
        }

        // VALIDAR VALOR
        val valor = montante.toDoubleOrNull()

        if (valor == null || valor <= 0) {
            Log.w(TAG, "Valor recebido invalido: $montante")
            return
        }

        // CARREGAR HISTORICO
        val historico = prefs.getString(HISTORICO, "") ?: ""

        // EVITAR REFERENCIAS DUPLICADAS
        val duplicado = historico.lines().any { linha ->

            val partes = linha.split("|")

            if (partes.size < 5) {
                false
            } else {
                try {
                    val textoAntigo = String(
                        Base64.decode(
                            partes[4],
                            Base64.NO_WRAP
                        ),
                        Charsets.UTF_8
                    )

                    textoAntigo.contains(
                        referencia,
                        ignoreCase = true
                    )

                } catch (e: Exception) {
                    false
                }
            }
        }

        if (duplicado) {
            Log.i(TAG, "Pagamento duplicado ignorado: $referencia")
            return
        }

        // CODIFICAR TEXTO E NOME
        val textoSeguro = Base64.encodeToString(
            textoCompleto.toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )

        val pessoaSegura = Base64.encodeToString(
            pessoa.toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )

        // CRIAR REGISTO NO FORMATO EXISTENTE
        val novo = listOf(
            System.currentTimeMillis().toString(),
            operadora,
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

        // GUARDAR
        val guardado = prefs.edit()
            .putString(HISTORICO, atualizado)
            .commit()

        if (guardado) {
            Log.i(
                TAG,
                "PAGAMENTO REGISTADO: $operadora | $montante MT | $pessoa | Ref: $referencia"
            )
        } else {
            Log.e(TAG, "Erro ao guardar pagamento no historico")
        }
    }
}
