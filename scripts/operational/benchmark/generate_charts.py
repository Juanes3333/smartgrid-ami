#!/usr/bin/env python3
import argparse,csv,statistics
from pathlib import Path
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
p=argparse.ArgumentParser();p.add_argument('summary');a=p.parse_args();src=Path(a.summary);out=src.parent/'graficas';out.mkdir(exist_ok=True)
with src.open() as f:r=list(csv.DictReader(f))
for key,label in [('throughput_load_observed_dgps','Persistidos observados/s durante carga'),('throughput_window_dgps','Persistidos/s (ventana completa)'),('http_p95_ms','Latencia HTTP p95 (ms; 200 vs 202)'),('visible_p95_ms','Visibilidad en BD p95 (ms; cota superior)'),('success_pct','Persistidos al plazo (%)'),('missing_pct','No persistidos al plazo (%)'),('client_backpressure','No enviados por saturación del cliente')]:
    fig,ax=plt.subplots(figsize=(7.5,4.5))
    for mode in ['mono','dist1','dist2']:
        rates=sorted({int(x['rate']) for x in r if x['mode']==mode}); vals=[]; xs=[]
        for rate in rates:
            v=[float(x[key]) for x in r if x['mode']==mode and int(x['rate'])==rate and x[key]!='']
            if v:xs.append(rate);vals.append(statistics.median(v))
        if xs:ax.plot(xs,vals,marker='o',label=mode)
    ax.set(xlabel='Carga ofrecida (datagramas/s)',ylabel=label);ax.grid(alpha=.25);ax.legend();fig.tight_layout();fig.savefig(out/(key+'.png'),dpi=160);plt.close(fig)
