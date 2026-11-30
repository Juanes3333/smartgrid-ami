#!/usr/bin/env python3
"""Observe committed IDs via PostgreSQL; no schema modifications. First visibility is an upper-bound proxy."""
import argparse,csv,json,subprocess,time
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('--out',required=True);p.add_argument('--container',required=True);p.add_argument('--interval',type=float,default=2);a=p.parse_args();d=Path(a.out)
for _ in range(120):
    if (d/'meta.json').exists():break
    time.sleep(.25)
else:raise SystemExit('meta.json not found')
m=json.loads((d/'meta.json').read_text()); prefix=m['prefix']; assert prefix.startswith('bench-') and all(c.isalnum() or c=='-' for c in prefix)
col,table=('message_id','ami_reading') if m['mode']=='mono' else ('id','telemetry')
seen={};snapshots=[];deadline=m['deadline_epoch']
def snapshot():
    t0=time.time();sql=f"SELECT {col} FROM {table} WHERE {col} LIKE '{prefix}%'"
    r=subprocess.run(['docker','exec',a.container,'psql','-X','-v','ON_ERROR_STOP=1','-U','smartgrid','-d','smartgrid','-Atc',sql],capture_output=True,text=True,timeout=25,check=True);t1=time.time()
    ids=set(r.stdout.splitlines());snapshots.append((t0,t1,len(ids)))
    for i in ids:seen.setdefault(i,t1)
    return ids
try:
    while time.time()<deadline:
        snapshot();time.sleep(max(0,min(a.interval,deadline-time.time())))
    final=snapshot()
    with (d/'deadline_ids.csv').open('w',newline='') as f:
        w=csv.writer(f);w.writerow(['id']);w.writerows((i,) for i in sorted(final))
    # Late arrivals are reported separately, not silently treated as permanent loss.
    time.sleep(10);late=snapshot()
    with (d/'observed.csv').open('w',newline='') as f:
        w=csv.writer(f);w.writerow(['id','first_visible_epoch']);w.writerows(sorted(seen.items()))
    with (d/'snapshots.csv').open('w',newline='') as f:
        w=csv.writer(f);w.writerow(['query_start_epoch','query_end_epoch','count']);w.writerows(snapshots)
    (d/'observation.json').write_text(json.dumps({'deadline_query_start':snapshots[-2][0],'deadline_query_end':snapshots[-2][1],'late_count':len(late),'interval':a.interval},indent=2))
except Exception as e:
    (d/'observer_error.txt').write_text(str(e));raise
