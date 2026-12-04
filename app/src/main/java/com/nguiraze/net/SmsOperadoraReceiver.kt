
package com.nguiraze.net

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import android.provider.Telephony
import android.util.Base64
import android.util.Log

class SmsOperadoraReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "NGUIRAZE_SMS"
        private const val PREFS = "nguiraze_net_dados"
        private const val HISTORICO = "pag_historico"
        private const val TABELA = "tabela_pacotes"
    }

    override fun onReceive(context: Context, intent: Intent) {

        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            return
        }

        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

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

        // =========================================
        // IDENTIFICAR M-PESA
        // =========================================

        val mpesa = Regex(
            """Confirmado\s+([A-Z0-9]+)\.\s*Recebeste\s+([\d.,]+)\s*MT\s+de\s+(258(?:84|85)\d{7})\s*-\s*(.+?)\s+aos\s+\d{1,2}/\d{1,2}/\d{2,4}""",
            RegexOption.IGNORE_CASE
        ).find(textoCompleto)

        // =========================================
        // IDENTIFICAR E-MOLA
        // =========================================

        val emola = Regex(
            """ID\s+Trans:\s*([A-Z0-9.]+)\.\s*Recebeu\s+([\d.,]+)\s*MT\s+de\s+(\d{9})\s*,\s*(.+?)\s+as\s+\d{2}:\d{2}:\d{2}""",
            RegexOption.IGNORE_CASE
        ).find(textoCompleto)

        if (mpesa != null) {

            operadora = "M-Pesa"
            referencia = mpesa.groupValues[1].trim()
            montante = mpesa.groupValues[2].replace(",", ".")
            pessoa = mpesa.groupValues[4].trim()

            // O número de quem pagou também é o destino
            numeroDestino = mpesa.groupValues[3].removePrefix("258")

        } else if (emola != null) {

            operadora = "E-Mola"
            referencia = emola.groupValues[1].trim()
            montante = emola.groupValues[2].replace(",", ".")
            pessoa = emola.groupValues[4].trim()

            // Procurar o número no conteúdo da transação
            val conteudo = Regex(
                """Conte[uú]do\s*:\s*(.*?)(?:\.?\s*(?:O seu novo saldo|Em caso de duvida|$))""",
                RegexOption.IGNORE_CASE
            ).find(textoCompleto)?.groupValues?.get(1) ?: ""

            val candidatos = Regex(
                """(?:258)?(?:84|85)[\d\s+\-().]{7,}"""
            ).findAll(conteudo)
                .mapNotNull { resultado ->

                    val digitos = resultado.value.filter {
                        it.isDigit()
                    }

                    val numero = when {
                        digitos.length == 12 &&
                            digitos.startsWith("258") ->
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

            // Só aceitar quando existe um único número válido
            numeroDestino = if (candidatos.size == 1) {
                candidatos.first()
            } else {
                ""
            }

        } else {
            Log.w(TAG, "SMS não reconhecido")
            return
        }

        // =========================================
        // VALIDAR VALOR
        // =========================================

        val valor = montante.toDoubleOrNull()

        if (valor == null || valor <= 0) {
            Log.w(TAG, "Valor inválido: $montante")
            return
        }

        // =========================================
        // CONSULTAR TABELA DE PREÇOS
        // =========================================

        val dadosTabela = prefs.getString(TABELA, "") ?: ""

        val precoInteiro = try {
            val decimal = montante.toBigDecimalOrNull()

            if (decimal != null &&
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

                    if (preco == precoInteiro && mb != null && mb > 0) {
                        mb
                    } else {
                        null
                    }
                }
            }

        } else {
            null
        }

        // =========================================
        // VERIFICAR REFERÊNCIA DUPLICADA
        // =========================================

        val historico = prefs.getString(HISTORICO, "") ?: ""

        val duplicado = if (referencia.isNotBlank()) {

            historico.lines().any { linha ->

                val partes = linha.split("|")

                val textoAntigo = try {
                    val codificado = partes.getOrNull(4) ?: ""

                    String(
                        Base64.decode(
                            codificado,
                            Base64.DEFAULT
                        ),
                        Charsets.UTF_8
                    )

                } catch (_: Exception) {
                    ""
                }

                textoAntigo.contains(
                    referencia,
                    ignoreCase = true
                )
            }

        } else {
            false
        }

        if (duplicado) {
            Log.i(TAG, "Pagamento duplicado: $referencia")
            return
        }

        // =========================================
        // PREPARAR DADOS PARA HISTÓRICO
        // =========================================

        val textoSeguro = Base64.encodeToString(
            textoCompleto.toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )

        val pessoaSegura = Base64.encodeToString(
            pessoa.toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )

        // Sem pacote correspondente: RESOLVIDO
        // Com pacote correspondente: PENDENTE
        val estado = if (pacoteEncontrado == null) {
            "RESOLVIDO"
        } else {
            "PENDENTE"
        }

        // Manter formato antigo de 6 campos
        val novo = listOf(
            System.currentTimeMillis().toString(),
            operadora,
            montante,
            pessoaSegura,
            textoSeguro,
            estado
        ).joinToString("|")

        val atualizado = if (historico.isBlank()) {
            novo
        } else {
            "$novo\n$historico"
        }

        // =========================================
        // GUARDAR PAGAMENTO
        // =========================================

        val guardado = prefs.edit()
            .putString(HISTORICO, atualizado)
            .commit()

        if (guardado) {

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

        } else {
            Log.e(TAG, "Erro ao guardar pagamento")
        }
    }
}
