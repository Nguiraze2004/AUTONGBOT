
package com.nguiraze.net

import android.content.Context

object HistoricoManager {

    private const val PREFS = "nguiraze_net_dados"
    private const val CHAVE_HISTORICO = "historico_transferencias"

    @Synchronized
    fun guardar(
        context: Context,
        numero: String,
        megas: Int,
        valor: Int,
        hora: String,
        simInfo: String,
        status: String,
        pedidoId: String = "",
        agenteId: String = "",
        deviceId: String = "",
        data: String = ""
    ) {
        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

        val linhas = (prefs.getString(CHAVE_HISTORICO, "") ?: "")
            .lines()
            .filter { it.isNotBlank() }
            .toMutableList()

        val novaLinha = listOf(
            numero,
            megas.toString(),
            valor.toString(),
            hora,
            simInfo,
            status,
            data,
            pedidoId,
            agenteId,
            deviceId
        ).joinToString("|")

        if (pedidoId.isBlank()) {
            linhas.add(0, novaLinha)
        } else {
            val indice = linhas.indexOfFirst { linha ->
                val p = linha.split("|")
                when {
                    p.size >= 10 -> p[7] == pedidoId
                    p.size == 9 -> p[6] == pedidoId
                    else -> false
                }
            }

            if (indice >= 0) {
                val p = linhas[indice].split("|").toMutableList()

                // Converter formato antigo de 9 campos para 10.
                if (p.size == 9) {
                    p.add(6, "")
                }

                while (p.size < 10) p.add("")

                p[0] = numero
                p[1] = megas.toString()
                p[2] = valor.toString()
                p[3] = hora
                p[4] = simInfo

                // Não permitir que uma atualização antiga
                // substitua uma confirmação de entrega.
                if (!p[5].equals("Entregue", true)) {
                    p[5] = status
                }

                if (data.isNotBlank()) p[6] = data

                p[7] = pedidoId

                if (agenteId.isNotBlank()) p[8] = agenteId
                if (deviceId.isNotBlank()) p[9] = deviceId

                linhas[indice] = p.joinToString("|")
            } else {
                linhas.add(0, novaLinha)
            }
        }

        prefs.edit()
            .putString(CHAVE_HISTORICO, linhas.joinToString("\n"))
            .commit()
    }
}
