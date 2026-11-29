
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

        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        val mensagens = Telephony.Sms.Intents.getMessagesFromIntent(intent)

        val textoCompleto = mensagens.joinToString("") {
            it.messageBody ?: ""
        }.trim()

        if (textoCompleto.isBlank()) return

        var operadora = ""
        var montante = ""
        var pessoa = ""
        var referencia = ""
        var numeroDestino = ""

        // M-PESA
        val mpesa = Regex(
            """Confirmado\s+([A-Z0-9]+)\.\s*Recebeste\s+([\d.,]+)\s*MT\s+de\s+(258(?:84|85)\d{7})\s*-\s*(.+?)\s+aos\s+\d{1,2}/\d{1,2}/\d{2,4}""",
            RegexOption.IGNORE_CASE
        ).find(textoCompleto)

        // E-MOLA
        val emola = Regex(
            """ID\s+Trans:\s*([A-Z0-9.]+)\.\s*Recebeu\s+([\d.,]+)\s*MT\s+de\s+(\d{9})\s*,\s*(.+?)\s+as\s+\d{2}:\d{2}:\d{2}""",
            RegexOption.IGNORE_CASE
        ).find(textoCompleto)

        if (mpesa != null) {

            operadora = "M-Pesa"
            referencia = mpesa.groupValues[1].trim()
            montante = mpesa.groupValues[2].replace(",", ".")
            pessoa = mpesa.groupValues[4].trim()

            // Retirar prefixo 258
            numeroDestino = mpesa.groupValues[3].removePrefix("258")

        } else if (emola != null) {

            operadora = "E-Mola"
            referencia = emola.groupValues[1].trim()
            montante = emola.groupValues[2].replace(",", ".")
            pessoa = emola.groupValues[4].trim()

            // Extrair números do Conteudo
            val conteudo = Regex(
                """Conte[uú]do\s*:\s*(.*?)(?:\.?\s*(?:O seu novo saldo|Em caso de duvida|$))""",
                RegexOption.IGNORE_CASE
            ).find(textoCompleto)?.groupValues?.get(1) ?: ""

            val candidatos = Regex(
                """(?:258)?(?:84|85)[\d\s+\-().]{7,}"""
            ).findAll(conteudo)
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
                        (it.startsWith("84") || it.startsWith("85"))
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
            Log.w(TAG, "SMS nao reconhecido")
            return
        }

        val valor = montante.toDoubleOrNull()

        if (valor == null || valor <= 0) return

        val historico = prefs.getString(HISTORICO, "") ?: ""

        // Evitar referencias duplicadas
        val duplicado = historico.lines().any { linha ->
            val partes = linha.split("|")

            if (partes.size < 5) {
                false
            } else {
                try {
                    val antigo = String(
                        Base64.decode(partes[4], Base64.NO_WRAP),
                        Charsets.UTF_8
                    )

                    antigo.contains(referencia, ignoreCase = true)

                } catch (_: Exception) {
                    false
                }
            }
        }

        if (duplicado) {
            Log.i(TAG, "Pagamento duplicado: $referencia")
            return
        }

        val textoSeguro = Base64.encodeToString(
            textoCompleto.toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )

        val pessoaSegura = Base64.encodeToString(
            pessoa.toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )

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

        val guardado = prefs.edit()
            .putString(HISTORICO, atualizado)
            .commit()

        if (guardado) {
            Log.i(
                TAG,
                "PAGAMENTO: $operadora | $montante MT | Destino: $numeroDestino | Ref: $referencia"
            )
        } else {
            Log.e(TAG, "Erro ao guardar pagamento")
        }
    }
}
