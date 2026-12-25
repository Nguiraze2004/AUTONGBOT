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
        data: String = "",
        saldoAntes: Int = -1,
    ) {
        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

        val meuDeviceId = AgentClusterManager.obterDeviceId(context)
        val meuAgenteId = AgentClusterManager.obterMeuAgenteId(context)
        val ehCentral = AgentClusterManager.isCentral(context)

        // Se este telemóvel for um EXECUTOR, não grava registos pertencentes a outros agentes
        if (!ehCentral && agenteId.isNotBlank()) {
            val agNorm = AgentClusterManager.normalizarAgenteId(agenteId)
            if (agNorm != meuAgenteId) return
        }
        if (!ehCentral && deviceId.isNotBlank() && deviceId != meuDeviceId) {
            return
        }

        val linhas = (prefs.getString(CHAVE_HISTORICO, "") ?: "")
            .lines()
            .filter { it.isNotBlank() }
            .toMutableList()

        val agFinal = if (agenteId.isBlank() && !ehCentral) meuAgenteId else agenteId
        val devFinal = deviceId.ifBlank { meuDeviceId }

        val novaLinha = listOf(
    numero,
    megas.toString(),
    valor.toString(),
    hora,
    simInfo,
    status,
    data,
    pedidoId,
    agFinal,
    devFinal,
    saldoAntes.toString()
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

                if (p.size == 9) {
                    p.add(6, "")
                }
                while (p.size < 11) p.add("")

                p[0] = numero
                if (megas > 0) p[1] = megas.toString()
                if (valor > 0) p[2] = valor.toString()
                p[3] = hora
                p[4] = simInfo

                // Nunca rebaixa um registo já confirmado como "Entregue"
                if (!p[5].equals("Entregue", ignoreCase = true)) {
                    p[5] = status
                }

                if (data.isNotBlank()) p[6] = data
                p[7] = pedidoId
                if (agFinal.isNotBlank()) p[8] = agFinal
                if (devFinal.isNotBlank()) p[9] = devFinal
                if (saldoAntes >= 0) p[10] = saldoAntes.toString()

                linhas[indice] = p.joinToString("|")
            } else {
                linhas.add(0, novaLinha)
            }
        }

        prefs.edit()
            .putString(CHAVE_HISTORICO, linhas.joinToString("\n"))
            .commit()
    }

    @Synchronized
    fun limparTudo(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .remove(CHAVE_HISTORICO)
            .commit()

        // Marca o corte de tempo e apaga o nó remoto para os dados antigos nunca voltarem
        InternetSyncManager.registarLimpezaHistorico(context)
    }
}
