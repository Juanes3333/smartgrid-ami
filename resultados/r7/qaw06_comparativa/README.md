# Monolito vs. distribuido: histórico R7 (205m05, tarde del 2026-11-29)

Siete corridas del año completo (756 864 000 lecturas), alternando versiones, una a la vez:

| # | Versión | Total | CPU total | Carga máx. | ¿Limpia? (carga < 6) |
|---|---|---|---|---|---|
| 1 | Monolito (`MonolithMain r7`) | 574,1 s | 471,7 s | 4,87 | Sí |
| 2 | Monolito | 521,2 s | 456,5 s | 3,23 | Sí |
| 3 | Distribuido, 1 worker (2 CPU / 4 GB) | 486,6 s | 476,9 s | 2,71 | Sí |
| 4 | Distribuido, 2 workers (1 CPU / 2 GB c/u) | 423,2 s | 478,7 s | 8,47 | No |
| 5 | Monolito | 1 276,3 s | 481,9 s | 38,32 | No |
| 6 | Distribuido, 2 workers | 499,2 s | 491,3 s | 12,89 | No |
| 7 | Distribuido, 2 workers | 501,3 s | 491,5 s | 14,54 | No |

- **Resultados:** los 4 CSV de las 7 corridas son idénticos (`cmp`) a los validados en `../qaw06_madrugada/` (960/960 contra la referencia del profesor). No se copian aquí.
- **Numeración:** cada carpeta tiene su propia secuencia: `qaw06_monolito/<n>_mono` y `qaw06_distribuido/<n>_dist<N>`.
- **Por corrida hay:**
  - `run_metadata.properties`: tiempos, CPU del proceso, heap y configuración; en el distribuido, `distributed.*`, la hora de llegada de cada resultado y el tiempo de cada tarea en su worker;
  - `data_quality.txt`;
  - el log (`r7_run_*` del monolito con `/usr/bin/time -v`; `r7_dist_*` del distribuido con los logs del servicio y de cada worker, su CPU y heap, y `docker stats` cada 10 s);
  - `.carga.txt` (carga cada 30 s), `.procesos_antes.txt` y `.properties`.
- **Registro de la serie:** `serie_intercalada*.out`. La serie se reinició dos veces: una por la carga masiva de otro equipo y otra para correr solo las 2 últimas corridas del distribuido.
- **Análisis:** `docs/informe/SECCIONES_PERSONA2.md` §5.2 y §5.4.
