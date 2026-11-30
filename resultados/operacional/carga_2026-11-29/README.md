# Pruebas de carga del tiempo real: monolito vs. distribuido (205m05, 2026-11-29, 21:36–21:51)

Scripts de Persona 3 (`scripts/operational/benchmark/`), orquestados con `serie_carga_205m05.sh`:
- **Ritmos ofrecidos:** 100, 250, 500 y 1 000 datagramas/s durante 30 s, con carga de lazo abierto de 64 hilos de cliente.
- **Datos:** la misma telemetría NORMAL para las dos arquitecturas.
- **Observación:** lo persistido se observa en PostgreSQL cada 2 s, con 30 s de gracia y 10 s más para lo que llega tarde.
- **Distribuido:** worker con 16 mensajes en paralelo. Entre corridas se esperó a que `TelemetryQueue` se vaciara; nunca hizo falta purgar.

| Versión | Ritmo | Enviados | Respondidos 2xx | Persistidos | Persistidos/s durante la carga | Latencia HTTP p95 | Visible en BD p95 |
|---|---|---|---|---|---|---|---|
| Monolito | 100 | 838 | 838 | 838 | 20,6 | 5 393 ms | 6 194 ms |
| Monolito | 250 | 906 | 906 | 906 | 22,9 | 4 923 ms | 5 758 ms |
| Monolito | 500 | 881 | 881 | 881 | 21,8 | 5 459 ms | 6 364 ms |
| Monolito | 1 000 | 944 | 944 | 944 | 24,4 | 3 333 ms | 4 685 ms |
| Distribuido, 1 worker | 100 | 2 103 | 2 103 | 2 103 | 59,6 | 1 195 ms | 4 272 ms |
| Distribuido, 1 worker | 250 | 2 113 | 2 113 | 2 113 | 61,4 | 1 216 ms | 2 952 ms |
| Distribuido, 1 worker | 500 | 1 889 | 1 889 | 1 889 | 55,5 | 1 622 ms | 3 538 ms |
| Distribuido, 1 worker | 1 000 | 2 786 | 2 786 | 2 786 | 83,8 | 1 065 ms | 2 697 ms |
| Distribuido, 2 workers | 100 | 2 919 | 2 919 | 2 919 | 89,6 | 824 ms | 3 116 ms |
| Distribuido, 2 workers | 250 | 2 813 | 2 813 | 2 813 | 86,9 | 1 086 ms | 2 767 ms |
| Distribuido, 2 workers | 500 | 2 848 | 2 848 | 2 848 | 85,3 | 963 ms | 2 732 ms |
| Distribuido, 2 workers | 1 000 | 2 960 | 2 960 | 2 960 | 90,1 | 896 ms | 2 728 ms |

**Lectura:**
- **Ninguna arquitectura perdió mensajes aceptados.** Todo lo que recibió respuesta 2xx quedó persistido dentro del plazo (`accepted_not_persisted = 0`).
- **Lo que no se procesó nunca llegó a enviarse.** El cliente lo registra como `client_backpressure`: el servidor no respondía a tiempo y los 64 hilos del cliente estaban ocupados. Por eso el `success_pct` del `resumen.csv`, calculado sobre lo ofrecido, es bajo a ritmos altos.
- **Capacidad sostenida:** el monolito persiste ~21–24 dg/s (un hilo HTTP, una transacción por datagrama), el distribuido con 1 worker ~56–84 dg/s y con 2 workers ~85–90 dg/s. Es decir, **~3,5–4 veces el monolito**, con latencia p95 de respuesta 3–6 veces menor.
- **Ninguna alcanza la meta de QAW-01** (1 000 dg/s durante 60 s con ≥ 99 % persistido). El límite del distribuido está en la entrada: el gateway confirma cada mensaje con escritura a disco en RabbitMQ. A eso se suma la persistencia operativa con commit por mensaje, en un único disco mecánico compartido por todos los equipos.
- **Recursos:** solo los workers tienen presupuesto igualado (1 CPU en total con 1 o con 2 workers). El distribuido usa además el gateway, la persistencia, RabbitMQ y su BD, cada uno con hasta 1 CPU. El monolito usa 1 CPU más 1 de su BD.

**Archivos:**
- `resumen.csv`: todas las métricas de `analyze_results.py`.
- `graficas/`: generadas en el PC con `generate_charts.py`.
- `<modo>-<ritmo>/`: `meta.json`, `observation.json`, `snapshots.csv` y la carga antes y después. Los CSV por mensaje (`requests.csv`, `observed.csv` y `deadline_ids.csv`, ~18 MB) quedan en 205m05, en `bench_serie/`.
- `bench_serie.out`: el registro completo.
