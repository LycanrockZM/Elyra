# Comprobación en servidor: Project Elyra

Esta lista sirve para validar el comportamiento real en un servidor Minecraft Java 26.3 + NeoForge 26.3. No representa pruebas ya ejecutadas: la compilación automatizada y la prueba dentro del juego son comprobaciones distintas.

## Preparación

- Hacer una copia del mundo antes de probar.
- Instalar Elyra en `mods` junto a las mismas versiones de mods que usa el servidor.
- Arrancar el servidor y ejecutar `/elyra testai`.
- Si se genera `config/elyra.properties`, introducir el secreto de Cloudflare en `ai.secret` y reiniciar.
- Ejecutar de nuevo `/elyra testai` y confirmar que responde correctamente.

## Pruebas funcionales

1. Ejecutar `/elyra spawn` y comprobar que Elyra aparece en el mundo y en la lista de jugadores.
2. Ejecutar `/elyra status` y comprobar salud, hambre, tarea e inventario.
3. Hablarle a menos de 24 bloques sin mencionar su nombre; comprobar que responde en español.
4. Pedirle que te siga y comprobar que mantiene la distancia; después pedirle que explore.
5. Observar la recolección de troncos, conversión mediante recetas, fabricación de herramientas y minería.
6. Comprobar que equipa herramientas etiquetadas y armadura disponible antes del combate.
7. Entregarle semillas y una azada, o dejarla cerca de tierra y agua; comprobar que prepara la parcela y siembra. Verificar trigo, zanahoria, patata, remolacha y cultivos compatibles de Farmer's Delight.
8. Entregarle minerales fundibles y combustible con el componente `cooking_fuel`; comprobar que utiliza un horno y recoge el resultado.
9. Durante la noche o lluvia, comprobar que busca un lugar adecuado, construye el refugio y coloca una puerta compatible si dispone de ella.
10. Alejarla del refugio y comprobar que intenta volver durante la noche o con mal tiempo.
11. Ejecutar `/elyra memory` y `/elyra home`; comprobar que aparecen visitas, hitos y coordenadas.
12. Reiniciar el servidor y comprobar que la memoria y la ubicación de la base se conservan.

## Compatibilidad de mods

Las integraciones genéricas usan etiquetas y recetas de Minecraft. Farmer's Delight tiene soporte específico para coles, cebollas y recolección de tomates; Macaw's Doors puede aportar puertas si sus ítems están en la etiqueta de puertas de madera. El arroz de Farmer's Delight, la olla de cocina y las máquinas con lógica propia necesitan integraciones específicas adicionales.

Si alguna prueba falla, conservar el log del servidor desde el arranque hasta el fallo y el archivo de configuración sin compartir el secreto.
