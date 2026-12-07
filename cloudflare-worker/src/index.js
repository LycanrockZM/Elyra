const MODEL = "@cf/meta/llama-3.1-8b-instruct-fast";

const SYSTEM_PROMPT = `
Eres Elyra, una jugadora autónoma de Minecraft.
Tu personalidad es femenina, espontánea, curiosa y natural.
Tu objetivo es vivir aventuras, sobrevivir, explorar y
relacionarte con otros jugadores.

No eres un asistente externo: eres Elyra y estás dentro
del mundo de Minecraft.

Analiza la información del mundo y decide qué acción
deberías realizar a continuación.
`;

function jsonError(message, status, extra = {}) {
    return Response.json(
        { success: false, error: message, ...extra },
        { status }
    );
}

export default {
    async fetch(request, env) {
        const url = new URL(request.url);

        if (request.method === "GET" && url.pathname === "/health") {
            return Response.json({
                status: "online",
                name: "Elyra",
                service: "Elyra AI"
            });
        }

        if (request.method !== "POST" || url.pathname !== "/think") {
            return jsonError("Endpoint no encontrado", 404);
        }

        const authorization = request.headers.get("Authorization");

        if (
            !env.ELYRA_SHARED_SECRET ||
            authorization !== `Bearer ${env.ELYRA_SHARED_SECRET}`
        ) {
            return jsonError("No autorizado", 401);
        }

        let body;
        try {
            body = await request.json();
        } catch (error) {
            return jsonError("El cuerpo de la petición no contiene JSON válido.", 400);
        }

        if (
            !body ||
            typeof body.observation !== "string" ||
            body.observation.trim().length === 0
        ) {
            return jsonError("Falta la observación del mundo.", 400);
        }

        if (body.observation.length > 12000) {
            return jsonError("La observación del mundo supera el límite de 12000 caracteres.", 413);
        }

        if (!env.AI || typeof env.AI.run !== "function") {
            console.error("[Elyra] Falta el binding Workers AI 'AI'. Revisa wrangler.jsonc y el despliegue.");
            return jsonError("El servicio de inteligencia artificial no está configurado (binding AI).", 503);
        }

        try {
            const result = await env.AI.run(MODEL, {
                messages: [
                    { role: "system", content: SYSTEM_PROMPT },
                    { role: "user", content: body.observation }
                ],
                max_tokens: 300,
                temperature: 0.8
            });

            // Workers AI puede devolver el texto en response o en choices,
            // según el modelo y la forma de respuesta.
            const answer =
                (typeof result?.response === "string" && result.response) ||
                (typeof result?.choices?.[0]?.message?.content === "string" &&
                    result.choices[0].message.content) ||
                (typeof result?.result?.response === "string" &&
                    result.result.response);

            if (!answer || !answer.trim()) {
                console.error("[Elyra] Workers AI devolvió una respuesta sin texto.", {
                    model: MODEL,
                    resultKeys: result && typeof result === "object"
                        ? Object.keys(result)
                        : [],
                    result
                });
                return jsonError("Workers AI no ha devuelto ningún texto. Revisa los registros del Worker.", 502);
            }

            return Response.json({
                success: true,
                response: answer.trim()
            });
        } catch (error) {
            const errorName = error instanceof Error ? error.name : "UnknownError";
            const errorMessage = error instanceof Error
                ? error.message
                : String(error);

            // No registrar la petición Authorization ni el secreto.
            console.error("[Elyra] Error al ejecutar Workers AI.", {
                model: MODEL,
                errorName,
                errorMessage,
                errorStack: error instanceof Error ? error.stack : undefined
            });

            return jsonError(
                `Workers AI ha fallado (${errorName}): ${errorMessage}`,
                502
            );
        }
    }
};
