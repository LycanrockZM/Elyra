# Project Elyra

Elyra es un acompañante autónomo para servidores Minecraft Java **26.3 con NeoForge 26.3**. El proyecto combina una capa de decisiones de IA remota con control de acciones deterministas en el servidor.

## Requisitos

- Minecraft Java Edition 26.3.
- NeoForge 26.3 compatible con la versión indicada en `gradle.properties`.
- Java 25 tanto en el servidor como en el entorno de compilación.
- Un servidor con permiso para instalar mods (por ejemplo, FalixNodes).
- Acceso HTTPS al Worker de Cloudflare AI configurado para Elyra.

## Instalación en el servidor

1. Instala NeoForge 26.3 en el servidor.
2. Descarga el JAR de Elyra desde el artefacto de la compilación validada de GitHub Actions.
3. Sube el JAR a la carpeta `mods` del servidor.
4. Inicia el servidor una vez y ejecuta `/elyra testai`.
5. Si falta `config/elyra.properties`, Elyra lo crea automáticamente con la URL del Worker y un secreto de ejemplo.
6. Edita `config/elyra.properties` e introduce en `ai.secret` el mismo secreto configurado como `ELYRA_SHARED_SECRET` en Cloudflare.
7. Reinicia el servidor y vuelve a ejecutar `/elyra testai`.

No publiques ni compartas el secreto. No lo introduzcas en mensajes, capturas, commits o archivos públicos.

## Configuración de IA

El archivo `config/elyra.properties` admite:

- `ai.enabled`: activa o desactiva las peticiones a la IA.
- `ai.url`: URL HTTPS del endpoint `/think` del Worker.
- `ai.secret`: secreto compartido para la autenticación Bearer.

La IA remota decide cómo responder y puede proponer acciones dentro de una lista permitida. El mod valida las acciones y ejecuta el movimiento, combate y supervivencia en el servidor. Una respuesta de texto de la IA no significa por sí sola que una acción del juego se haya completado.

## Sistemas incluidos

- Conversación con IA remota, personalidad y memoria conversacional persistente.
- Movimiento autónomo con búsqueda de rutas, exploración, seguimiento y defensa.
- Supervivencia básica: hambre, comida, recogida de objetos y minería.
- Fabricación inicial consultando las recetas cargadas por Minecraft y los datapacks.
- Refugio de emergencia construido con materiales del inventario y coordenadas de base guardadas.
- Cultivo de trigo, zanahorias, patatas y remolacha, además de coles y cebollas de Farmer's Delight; recoge tomates maduros con su mecánica de recolección y rebrote.
- Fundición real en un bloque de horno, consultando las recetas de fundición y el componente de combustible de Minecraft 26.3, incluidos los combustibles registrados por mods.
- Registro persistente de sectores explorados, hitos y ubicación de la base.

La integración con mods aprovecha etiquetas y recetas registradas: reconoce herramientas, troncos y minerales compatibles, usa recetas de fabricación/fundición de mods, admite cultivos seleccionados de Farmer's Delight y coloca puertas etiquetadas como puertas de madera (incluidas las de Macaw's Doors). El arroz de Farmer's Delight y las estaciones de cocina/máquinas con lógica propia todavía requieren integración específica. No se promete compatibilidad funcional universal con cualquier mod.

## Comandos

Los comandos requieren permisos de operador:

- `/elyra spawn`: invoca a Elyra en tu posición.
- `/elyra remove`: la retira del servidor.
- `/elyra status`: muestra salud, hambre, tarea e inventario.
- `/elyra memory`: muestra el resumen de memoria persistente del mundo y sus hitos.
- `/elyra home`: muestra las coordenadas de la base registrada.
- `/elyra testai`: comprueba la conexión con el servicio de IA.

## Datos persistentes

Elyra guarda sus datos en la carpeta `config` del servidor:

- `elyra.properties`: conexión y autenticación de IA.
- `elyra-memory.json`: memoria conversacional reciente.
- `elyra-world-memory.json`: sectores visitados e hitos registrados.

Haz una copia de seguridad de estos archivos antes de actualizar o mover el servidor.

## Estado y límites de compatibilidad

Elyra utiliza datos de registros y etiquetas de Minecraft para reconocer recursos y ciertos elementos de mods. Esto permite compatibilidad parcial con contenido que siga convenciones comunes, pero **no equivale a compatibilidad funcional universal con cualquier mod**. Máquinas, interfaces, herramientas especiales, recetas personalizadas y bloques con lógica propia necesitan integración específica o reglas adaptadas.

La compilación automatizada comprueba que el código compila y empaqueta el mod. No sustituye una prueba de juego real en un servidor con el conjunto concreto de mods del usuario.

## Desarrollo

El proyecto usa Gradle y Java 25. Para compilar localmente:

```bash
./gradlew clean build
```

La acción de GitHub ejecuta la misma compilación para la rama principal, la rama de trabajo de autonomía y las solicitudes de integración.
