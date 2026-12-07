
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
            return Response.json(
                { error: "Endpoint no encontrado" },
                { status: 404 }
            );
        }

        const authorization = request.headers.get("Authorization");

        if (
            !env.ELYRA_SHARED_SECRET ||
            authorization !== `Bearer ${env.ELYRA_SHARED_SECRET}`
        ) {
            return Response.json(
                { error: "No autorizado" },
                { status: 401 }
            );
        }

        try {
            const body = await request.json();

            if (typeof body.observation !== "string") {
                return Response.json(
                    { error: "Falta la observación del mundo" },
                    { status: 400 }
                );
            }

            const result = await env.AI.run(MODEL, {
                messages: [
                    {
                        role: "system",
                        content: SYSTEM_PROMPT
                    },
                    {
                        role: "user",
                        content: body.observation
                    }
                ],
                max_tokens: 300,
                temperature: 0.8
            });

            return Response.json({
                success: true,
                response: result.response
            });

        } catch (error) {
            return Response.json(
                {
                    success: false,
                    error: "No se pudo procesar la decisión"
                },
                { status: 500 }
            );
        }
    }
};
