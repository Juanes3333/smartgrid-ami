# Proyecto final Ingeniería de Software IV: Restrepo, Escudero y Cifuentes (205m05)

Todos los comandos se corren **desde esta carpeta**:

```bash
ssh swarch@10.147.20.65
cd ~/proyecto_final_ingsoft_Restrepo_Escudero_Cifuentes
```

| Carpeta | Qué tiene |
|---|---|
| `config/` | Configuración del análisis R7: `r7-205m05.properties` (año completo) y `r7-sample.properties` (muestra de 2,1 M filas, segundos) |
| `dist/` | Ejecutables: monolito, R7, `distribuida-r7/` (servicio, workers y compose) y `operacional/` (gateway, workers y simuladores) |
| `scripts/` | `r7/` (análisis histórico) y `operacional/` (tiempo real, consola del COD y pruebas de carga) |
| `resultados/` | Evidencia de todas las corridas (también está en GitHub) |
| `runtime/` | Salidas de las demos y pruebas |

El dataset está en `~/ingesoft_iv_proyecto_final_datos/dataset_anual_completo`. No se copia ni se mueve.

---

## 1. Consola del COD (monolito en tiempo real), la demo principal

```bash
bash scripts/operacional/cod_demo_205m05.sh start
```
Levanta el **monolito** con su PostgreSQL, la **consola del COD** con la topología real (mapa de Cali, 4 circuitos y 80 transformadores) y los **simuladores** enviando datagramas con alarmas.

**Para verla desde un portátil,** con un túnel en otra terminal del PC:
```bash
ssh -L 8081:127.0.0.1:38091 swarch@10.147.20.65
```
Luego se abre **http://localhost:8081** y se entra con **`admin` / `admin123`**.

```bash
bash scripts/operacional/cod_demo_205m05.sh stop
```
Apaga el monolito, los simuladores y la base de datos de la demo.

---

## 2. Análisis histórico R7 en el monolito (balance y pérdidas del año)

```bash
bash scripts/r7/run_r7_remote.sh $PWD/dist/monolito-base.jar:$PWD/dist/analitica-r7-final.jar config/r7-sample.properties 2g --monolith
```
Corre el análisis **dentro del monolito** (un proceso, secuencial) con la **muestra**. Tarda segundos.

```bash
bash scripts/r7/run_r7_remote.sh $PWD/dist/monolito-base.jar:$PWD/dist/analitica-r7-final.jar config/r7-205m05.properties 4g --monolith
```
Lo mismo con el **año completo** (757 M lecturas). Tarda **~8–9 min**.

Los resultados quedan en `config/r7-output-sample/` o `config/r7-output-full/`:
- `transformer_monthly.csv` y `circuit_monthly.csv`: balance y % de pérdidas por mes;
- `transformer_summary.csv`: ranking de transformadores con más pérdidas;
- `run_metadata.properties`: tiempo, CPU y memoria.

El log con el uso de recursos (`r7_run_<fecha>.log`) queda en la carpeta desde donde se corrió el comando.

---

## 3. Análisis histórico R7 en el distribuido (RabbitMQ y workers)

```bash
export AMI_RABBIT_USER=ami_r7 AMI_RABBIT_PASSWORD=$(head -c 12 /dev/urandom | od -An -tx1 | tr -dc 0-9a-f) AMI_HISTDB_PASSWORD=$(head -c 12 /dev/urandom | od -An -tx1 | tr -dc 0-9a-f)
DIST_DIR=dist/distribuida-r7 bash scripts/r7/r7_stack.sh up
```
Pone contraseñas al azar (solo en esta terminal) y levanta **RabbitMQ** y **PostgreSQL** (balance mensual) en contenedores.

```bash
bash scripts/r7/run_r7_distributed_remote.sh dist/distribuida-r7 config/r7-205m05.properties 2
```
Levanta el **servicio coordinador** y **2 workers**, pide el análisis por HTTP (`POST /api/analyses`), espera a que termine y deja los mismos archivos que el monolito. Tarda **~8 min**. Con `1` en vez de `2` se usa un solo worker.

```bash
DIST_DIR=dist/distribuida-r7 bash scripts/r7/r7_stack.sh down
```
Apaga RabbitMQ y PostgreSQL.

---

## 4. Tiempo real distribuido (gateway, colas, workers y BD operativa)

```bash
bash scripts/operacional/prueba_integracion_205m05.sh > runtime/prueba_integracion/salida.out 2>&1
```
Hace todo de punta a punta, en ~10 min, y al final lo apaga:
- levanta RabbitMQ, el **gateway**, la **persistencia**, los **3 workers** y la BD operativa;
- corre los **3 simuladores** (medidores, macromedidores y terminal de campo);
- prueba la **idempotencia**, un **datagrama inválido** y el **journal** (gateway caído y reenvío).

El resultado queda en `runtime/prueba_integracion/salida.out`.

---

## 5. Pruebas experimentales

```bash
RATES="100 250 500 1000" BENCH_SECONDS=30 bash scripts/operacional/benchmark/serie_carga_205m05.sh resultados/operacional/carga_nueva
```
**Pruebas de carga** del tiempo real: monolito vs. distribuido con 1 y 2 workers, a cada ritmo. Tarda **~20 min** y deja `resumen.csv`. Las gráficas se hacen en el PC con `python scripts/operational/benchmark/generate_charts.py resumen.csv`, porque el servidor no tiene matplotlib.

```bash
bash scripts/operacional/benchmark/confiabilidad_205m05.sh resultados/operacional/confiabilidad_nueva
```
**Confiabilidad (QAW-02):** 100 alarmas de corte con el gateway apagado 10 s; verifica que no se pierda ninguna. Tarda ~3 min.

```bash
MODES="mono dist1 dist2" bash scripts/r7/serie_intercalada.sh
```
**Serie del histórico (QAW-06):** alterna monolito y distribuido con el año completo. Tarda ~25 min por cada 3 corridas, y deja la evidencia en `resultados/r7/qaw06_comparativa/`.

---

## Revisar que no quede nada encendido

```bash
docker ps --format '{{.Names}}' | grep -E 'ami-r7|ami-cod|ami-bench' || echo "nada nuestro encendido"
```

> **El servidor es compartido con otros equipos:** no se lanzan dos pruebas a la vez, y al terminar se apaga todo.
