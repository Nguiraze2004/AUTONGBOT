
package com.nguiraze.net

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Base64
import android.util.Log

class SmsOperadoraReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        Log.i(
    "NGUIRAZE_SMS",
    "RECEPTOR ACTIVADO: ${intent.action}"
)

        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            return
        }

        val prefs = context.getSharedPreferences(
            "nguiraze_net_dados",
            Context.MODE_PRIVATE
        )

        val mensagens = Telephony.Sms.Intents.getMessagesFromIntent(intent)

        for (mensagem in mensagens) {

            val texto = mensagem.messageBody ?: ""
            val textoLimpo = texto.trim()

            if (textoLimpo.isBlank()) continue

            var operadora = ""
            var montante = ""
            var pessoa = ""
            var referencia = ""

            // RECONHECER M-PESA
            val mpesa = Regex(
                """Confirmado\s+([A-Z0-9]+).*?Recebeste\s+([\d.,]+)\s*MT\s+de\s+(258\d{9}|\d{9})\s*-\s*(.+?)\s+ aos""",
                RegexOption.IGNORE_CASE
            ).find(textoLimpo)

            // RECONHECER E-MOLA
            val emola = Regex(
                """ID\s+Trans:\s*([A-Z0-9.]+).*?Recebeu\s+([\d.,]+)\s*MT\s+de\s+(\d{9})\s*,\s*(.+?)\s+as\s+""",
                RegexOption.IGNORE_CASE
            ).find(textoLimpo)

            if (mpesa != null) {

                operadora = "M-Pesa"
                referencia = mpesa.groupValues[1]
                montante = mpesa.groupValues[2]
                pessoa = mpesa.groupValues[3]

            } else if (emola != null) {

                operadora = "E-Mola"
                referencia = emola.groupValues[1]
                montante = emola.groupValues[2]
                pessoa = emola.groupValues[3]

            } else {
                continue
            }

            // EVITAR REFERÊNCIAS REPETIDAS
            val historico = prefs.getString(
                "pag_historico",
                ""
            ) ?: ""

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

            if (duplicado) continue

            // CODIFICAR DADOS
            val textoSeguro = Base64.encodeToString(
                textoLimpo.toByteArray(Charsets.UTF_8),
                Base64.NO_WRAP
            )

            val pessoaSegura = Base64.encodeToString(
                pessoa.toByteArray(Charsets.UTF_8),
                Base64.NO_WRAP
            )

            // CRIAR REGISTO NO FORMATO EXISTENTE
            val novo = listOf(
                mensagem.timestampMillis.toString(),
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

            prefs.edit()
                .putString("pag_historico", atualizado)
                .apply()

            Log.i(
                "NGUIRAZE_SMS",
                "Pagamento registado: $operadora | $montante MT | $pessoa"
            )
        }
    }
}
