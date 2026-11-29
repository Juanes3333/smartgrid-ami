# Pendientes del equipo

Última actualización: 2026-11-29. Cada pendiente también está como *issue* en GitHub, con la etiqueta de su responsable.

**Cómo subir el trabajo:** cada integrante sube lo suyo **con su propia cuenta**, en la carpeta indicada, para que la autoría quede registrada. Nada del dataset se sube al repositorio: ni la telemetría ni la topología. Los datos se procesan en 205m05.

## Persona 1: arquitectura, patrones y UML

| # | Pendiente | Dónde va | Bloquea a |
|---|---|---|---|
| 1.1 | ~~CSV directo vs. PostgreSQL (B9)~~ **Acordado (Persona 1 y Alejo, 2026-11-28):** CSV directo; workers y dataset del prototipo en 205m05; PostgreSQL queda como arquitectura objetivo. **Falta:** reflejarlo en el Deployment y su justificación | `docs/arquitectura/deployment/` | Persona 2 (despliegue de los workers) |
| 1.2 | Registrar **DP-06 = partición por mes** en `DECISIONES_ARQUITECTONICAS.md` (en curso, Persona 1) | `docs/arquitectura/deployment/` | Informe |
| 1.3 | Diagrama de Deployment del monolito: **opcional** (el enunciado no lo pide aparte). Es de Persona 1; Persona 2 aporta cómo corre R7 dentro del monolito cuando exista `src/monolito-base/` | `docs/arquitectura/` | — |
| 1.4 | Subir el **`.vpp` definitivo** y las versiones finales del Deployment distribuido y del CUC | `docs/arquitectura/` | Entrega |
| 1.5 | ~~Revisar lo publicado~~ **Hecho (2026-11-28):** se quitó todo el análisis del trabajo de otro equipo. Persona 1 reemplaza los archivos al subir sus versiones finales | `docs/arquitectura/` | — |
| 1.6 | Con el equipo: alertas de críticos de R7 (P8) y si `src/analitica-r7/` queda como módulo compartido (P9) | `docs/arquitectura/` | Persona 2 |

## Persona 3: simulador, ingesta, integración y pruebas de carga

| # | Pendiente | Dónde va | Bloquea a |
|---|---|---|---|
| 3.1 | ~~Subir el **monolito**~~ **Hecho (2026-11-29):** entrada `R7Integration.run(Path)` y CLI `MonolithMain r7 <config>` | `src/monolito-base/` | Persona 2 (integrar R7 en el monolito) |
| 3.2 | ~~Subir el **simulador**~~ **Primera versión subida (2026-11-29)** | `src/simulador-ami/` | Pruebas de carga |
| 3.3 | Aprobar o cambiar el **esquema JSON** de tarea y resultado (borrador en `RESPUESTA_PERSONA2_DISTRIBUIDO.md` §3) | `docs/coordinacion/` | Persona 2 (adaptador RabbitMQ) |
| 3.4 | Nombres de **exchange y colas**; **cómo se dispara** un análisis y **cómo se consulta su estado**; **host y versión** de RabbitMQ; librería cliente y de JSON | `docs/coordinacion/` | Persona 2 |
| 3.5 | **Número de workers** de analítica para las pruebas (DP-11) | `docs/coordinacion/` | Medición del distribuido |
| 3.6 | ~~Estructura base de **`src/arquitectura-distribuida/`**~~ **Hecho (2026-11-29):** topología RabbitMQ y paquete `co.edu.icesi.smartgrid.distributed.analytics` para los adaptadores R7 | `src/arquitectura-distribuida/` | Persona 2 |
| 3.7 | Con el equipo: códigos de evento para **sobrecarga y Last Gasp**. El dataset solo trae `VOLTAGE_SAG` y `TAMPER_ALARM` | `docs/r7/FORMATO_DATASET_AMI.md` | Simulador |

## Equipo o profesor

| # | Decisión | Estado |
|---|---|---|
| E.0 | ~~Confirmación de Alejo~~: el prototipo lee el CSV directo en 205m05 y PostgreSQL queda como arquitectura objetivo | **Confirmado (2026-11-28)** |
| E.1 | **Umbral de criticidad** de transformadores: % de pérdidas y meses consecutivos. Cualquier valor entre 3,64 % y 16,71 % reproduce la clasificación del profesor | Pendiente (B4) |
| E.2 | **Criterio de criticidad de circuitos**. El fraude se diluye en el circuito: el máximo mensual es 5,33 % | Pendiente (B4) |
| E.3 | Interpretación de **pérdidas negativas** y si existe un medidor de cabecera por circuito | Pregunta al profesor (B7) |
| E.4 | **Ventana de uso de 205m05** para las corridas comparativas. Es compartida y corre Nexus y Jenkins | Pendiente (B8) |
| E.5 | **Nombres de los integrantes** y rol de cada uno, para el `README.md` | Pendiente |
| E.6 | Dónde y cómo se entrega el **informe** (el DOCX del equipo) | Pendiente |

## Persona 2: lo que haré al recibir cada insumo

| Cuando llegue | Haré |
|---|---|
| 3.1 | ~~Integrar R7 en el monolito y medir~~ **Hecho (2026-11-29):** `MonolithMain r7`, 3 corridas (`resultados/r7/qaw06_comparativa/`) |
| 3.3 y 3.4 | ~~Adaptador RabbitMQ~~ **Hecho (2026-11-29):** coordinador, workers, agregador, `monthly_balance` en PostgreSQL y API HTTP en contenedores |
| 3.5 | ~~Medir el distribuido~~ **Hecho (2026-11-29):** 1 worker (1 corrida) y 2 workers (3 corridas, contaminadas por carga de otros equipos) |
| E.1 y E.2 | Configurar el umbral y regenerar los resúmenes, sin cambiar código |
| — | Hecho: secciones del informe §5.1, §5.2 (histórico) y §5.4 (R7) en `docs/informe/SECCIONES_PERSONA2.md`; serie QAW-06 del histórico solo (secuencial vs. partido por mes) hecha el 2026-11-29: 4 corridas limpias por versión, medianas de 480,4 s y 483,8 s, resultados idénticos (`resultados/r7/qaw06_madrugada/`) |

Detalle de cada bloqueo: `docs/coordinacion/BLOCKERS_PERSONA2.md`.
