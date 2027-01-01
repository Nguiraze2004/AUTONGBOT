// firebaseSync.js
const FIREBASE_URL = "https://autongbot-default-rtdb.firebaseio.com";
const TIMEOUT_AGENTE_ONLINE_MS = 90_000; // 90s sem heartbeat = offline

/**
 * Escolhe o melhor agente online lendo /ngsync_agents.json
 */
async function escolherAgenteOnline(fallback = "AGENTE_1") {
  try {
    const res = await fetch(`${FIREBASE_URL}/ngsync_agents.json`);
    if (!res.ok) return fallback;

    const agents = await res.json();
    if (!agents || typeof agents !== "object") return fallback;

    const agora = Date.now();
    const candidatos = Object.values(agents)
      .filter((a) => a && a.agenteId && agora - (a.lastSeen || 0) <= TIMEOUT_AGENTE_ONLINE_MS)
      .map((a) => ({
        agenteId: a.agenteId,
        totalUsados: (a.sim1Usados || 0) + (a.sim2Usados || 0),
        fila: a.filaTamanho || 0,
        emExecucao: Boolean(a.emExecucao),
      }))
      .sort((a, b) => {
        if (a.emExecucao !== b.emExecucao) return a.emExecucao ? 1 : -1;
        if (a.fila !== b.fila) return a.fila - b.fila;
        return a.totalUsados - b.totalUsados;
      });

    return candidatos.length > 0 ? candidatos[0].agenteId : fallback;
  } catch {
    return fallback;
  }
}

/**
 * Envia um pedido para /ngsync_send/{id}.json
 */
async function enviarPedidoParaApp({
  id,
  numero,
  nomeCliente = "",
  megas,
  valor = 0,
  sim = 1,
  agenteId = null,
}) {
  const numeroLimpo = String(numero).replace(/\D/g, "").slice(-9);
  if (!id || numeroLimpo.length !== 9 || Number(megas) <= 0) {
    throw new Error("Dados inválidos: id, número (9 dígitos) ou megas.");
  }

  const agenteDestino = agenteId || (await escolherAgenteOnline("AGENTE_1"));

  const payload = {
    id: String(id).trim(),
    numero: numeroLimpo,
    nomeCliente: String(nomeCliente || "").trim(),
    megas: Number(megas),
    valor: Number(valor || 0),
    sim: Math.min(2, Math.max(1, Number(sim) || 1)),
    agenteId: agenteDestino,
    centralDeviceId: "TER_BOT",
    status: "PENDENTE",
    criadoEm: Date.now(),
  };

  const res = await fetch(`${FIREBASE_URL}/ngsync_send/${payload.id}.json`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  });

  if (!res.ok) {
    throw new Error(`Falha ao enviar para Firebase: HTTP ${res.status}`);
  }

  return { ok: true, id: payload.id, agenteId: agenteDestino };
}

/**
 * Consulta /ngsync_status/{id}.json até concluir ou atingir o tempo limite
 */
async function aguardarStatusPedido(id, { timeoutMs = 120_000, intervaloMs = 2_500 } = {}) {
  const inicio = Date.now();

  while (Date.now() - inicio < timeoutMs) {
    try {
      const res = await fetch(`${FIREBASE_URL}/ngsync_status/${id}.json`);
      if (res.ok) {
        const st = await res.json();
        const status = st?.status ? String(st.status).toUpperCase() : "";

        if (["CONCLUIDO", "FALHOU", "INCERTO"].includes(status)) {
          return {
            finalizado: true,
            status,
            agenteId: st.agenteId || "",
            sim: st.sim || 1,
            timestamp: st.timestamp || Date.now(),
          };
        }
      }
    } catch {
      // ignora erro temporário de rede e tenta novamente
    }

    await new Promise((r) => setTimeout(r, intervaloMs));
  }

  return { finalizado: false, status: "TIMEOUT" };
}

module.exports = {
  escolherAgenteOnline,
  enviarPedidoParaApp,
  aguardarStatusPedido,
};
