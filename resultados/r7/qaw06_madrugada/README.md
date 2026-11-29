# Serie QAW-06 del histórico R7 (205m05, madrugada del 2026-11-29)

Compara el análisis anual **secuencial** con el **partido por mes**. Las dos versiones corren en un solo proceso,
así que esto **no** es la comparación monolito vs. distribuido. Esa comparación está pendiente: issues #19 y #21.

- **Resumen por corrida:** `resumen_corridas.csv`.
- **Resumen por versión:** `resumen_modos.csv`, con mediana, mínimo y máximo **solo de corridas limpias**: la carga de 1 min nunca llegó a 4 durante la corrida.
- **Por corrida `<n>_<modo>`:**
  - `.properties`: la configuración usada;
  - `.out`: la salida completa;
  - `.carga.txt`: la carga cada 30 s;
  - `.procesos_antes.txt`: los procesos con más CPU antes de empezar;
  - `<n>_<modo>/`: `run_metadata.properties`, `data_quality.txt` y el log con `/usr/bin/time -v`.
- **Registro de la serie:** `serie_*.out`, `serie.out` y `relevo.out`, con las horas de cada franja, las franjas saltadas y los relanzamientos.
- **CSV de resultados:** no se copian, porque son idénticos (`cmp`) entre las 9 corridas y a los de `../anual_2025/`.
- **Huecos en la numeración:** las corridas 1 y 2 se omitieron porque la franja de las 00:40 se saltó por carga alta. La partida por mes de la franja de la 1:00 tampoco corrió, por un error del script que ya está corregido. La corrida 3 se descarta por carga: llegó a 4,03.

Se generó con `scripts/r7/run_qaw06_series.sh` y `scripts/r7/summarize_qaw06.sh` (`CLEAN_MAX_LOAD=4`).
El análisis está en `docs/informe/SECCIONES_PERSONA2.md` §5.4.
