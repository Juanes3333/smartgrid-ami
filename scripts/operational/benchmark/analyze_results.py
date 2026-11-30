#!/usr/bin/env python3
import argparse,csv,json,math,statistics
from pathlib import Path

def read(p):
    with p.open(newline='') as f:return list(csv.DictReader(f))
def p95(xs):return sorted(xs)[math.ceil(len(xs)*.95)-1] if xs else ''
def mean(xs):return statistics.mean(xs) if xs else ''
def summarize(d):
    m=json.loads((d/'meta.json').read_text());o=json.loads((d/'observation.json').read_text());r=read(d/'requests.csv');seen={x['id']:float(x['first_visible_epoch']) for x in read(d/'observed.csv')}; final={x['id'] for x in read(d/'deadline_ids.csv')};ids={x['id'] for x in r};assert len(ids)==m['target']==len(r) and final<=ids
    sent=[x for x in r if x['sent_epoch']];ok=[x for x in sent if 200<=int(x['http_status'])<300]; good=[x for x in sent if x['id'] in final];http=[(float(x['end_epoch'])-float(x['sent_epoch']))*1000 for x in ok];visible=[(seen[x['id']]-float(x['sent_epoch']))*1000 for x in good];n=len(r); k=len(final); accepted={x['id'] for x in ok}; active=m['seconds']+m['grace']; actual_window=o['deadline_query_end']-m['start_epoch'];
    return dict(run=d.name,mode=m['mode'],rate=m['rate'],duration_s=m['seconds'],target=n,attempted=len(sent),client_backpressure=n-len(sent),http_2xx=len(ok),http_non2xx_or_error=len(sent)-len(ok),persisted_deadline=k,persisted_after_extra_10s=o['late_count'],not_persisted_deadline=n-k,accepted_not_persisted=len(accepted-final),success_pct=100*k/n,missing_pct=100*(n-k)/n,http_mean_ms=mean(http),http_p95_ms=p95(http),visible_mean_ms=mean(visible),visible_p95_ms=p95(visible),visible_by_end_of_load=sum(t<=m['start_epoch']+m['seconds'] for t in seen.values()),throughput_load_observed_dgps=sum(t<=m['start_epoch']+m['seconds'] for t in seen.values())/m['seconds'],throughput_window_dgps=k/actual_window,deadline_query_lag_s=o['deadline_query_end']-m['deadline_epoch'],qaw01_target_met=(k>=.99*n and m['rate']==1000 and m['seconds']==60 and o['deadline_query_end']-m['deadline_epoch']<=2),observation_interval_s=o['interval'])
if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--one');p.add_argument('--root');a=p.parse_args();dirs=[Path(a.one)] if a.one else sorted(x.parent for x in Path(a.root).rglob('observation.json')); rows=[summarize(d) for d in dirs];assert rows,'No complete runs';dest=(Path(a.one) if a.one else Path(a.root))/'resumen.csv';
    with dest.open('w',newline='') as f:w=csv.DictWriter(f,fieldnames=list(rows[0]));w.writeheader();w.writerows(rows)
    print(dest)
