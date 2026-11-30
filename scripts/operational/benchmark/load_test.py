#!/usr/bin/env python3
"""Open-loop load; no retries. Identical normal telemetry for both architectures."""
import argparse,csv,datetime,http.client,json,queue,threading,time,uuid
from pathlib import Path
from urllib.parse import urlsplit

def payload(i, base):
    d=i%720; t=d//9; k=d%9
    tr=f'T-{(t//20+1)*100+t%20+1}'
    meter=f'SM-{t*8+k+1:04d}' if k<8 else f'MACRO-{tr}'
    ts=(base+datetime.timedelta(seconds=i//720)).strftime('%Y-%m-%d %H:%M:%S')
    return f'{meter},{tr},{ts},120.0,1.000,{10+i//720*.01:.2f},NORMAL'

def run(a):
    out=Path(a.out);out.mkdir(parents=True,exist_ok=False)
    u=urlsplit(a.url); assert u.scheme=='http' and u.hostname in ('localhost','127.0.0.1'), 'Solo endpoints locales autorizados'
    prefix='bench-'+uuid.uuid4().hex+'-'; n=a.rate*a.seconds
    q=queue.Queue(maxsize=a.threads*2); rows=[None]*n
    base=datetime.datetime.now(datetime.timezone.utc).replace(tzinfo=None)
    start=time.monotonic()+1; epoch=time.time()+1
    def worker():
        conn=None
        while True:
            job=q.get()
            if job is None: break
            i,scheduled=job; mid=prefix+str(i); sent=time.time(); status=0; err=''
            try:
                if conn is None: conn=http.client.HTTPConnection(u.hostname,u.port,timeout=a.timeout)
                conn.request('POST',u.path or '/telemetry',payload(i,base),{'X-Message-Id':mid,'Content-Type':'text/csv'})
                res=conn.getresponse();status=res.status;res.read()
            except Exception as e:
                err=type(e).__name__
                if conn: conn.close()
                conn=None
            rows[i]=(mid,scheduled,sent,time.time(),status,err)
        if conn:conn.close()
    threads=[threading.Thread(target=worker) for _ in range(a.threads)]
    for t in threads:t.start()
    meta={'prefix':prefix,'mode':a.mode,'rate':a.rate,'seconds':a.seconds,'grace':a.grace,'threads':a.threads,'timeout':a.timeout,'target':n,'start_epoch':epoch,'deadline_epoch':epoch+a.seconds+a.grace}
    (out/'meta.tmp').write_text(json.dumps(meta,indent=2)); (out/'meta.tmp').rename(out/'meta.json')
    for i in range(n):
        due=start+i/a.rate; wait=due-time.monotonic()
        if wait>0:time.sleep(wait)
        scheduled=epoch+i/a.rate
        try:
            if time.monotonic()>=start+a.seconds:raise queue.Full
            q.put_nowait((i,scheduled))
        except queue.Full:rows[i]=(prefix+str(i),scheduled,'','',0,'client_backpressure')
    for _ in threads:q.put(None)
    for t in threads:t.join()
    with (out/'requests.csv').open('w',newline='') as f:
        w=csv.writer(f);w.writerow(['id','scheduled_epoch','sent_epoch','end_epoch','http_status','error']);w.writerows(rows)
    print(f'{a.mode}: {n} programados, {sum(bool(r[2]) for r in rows)} intentados')

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--url',required=True);p.add_argument('--mode',required=True,choices=['mono','dist1','dist2']);p.add_argument('--rate',type=int,required=True);p.add_argument('--seconds',type=int,default=60);p.add_argument('--grace',type=int,default=30);p.add_argument('--threads',type=int,default=64);p.add_argument('--timeout',type=float,default=10);p.add_argument('--out',required=True);a=p.parse_args();assert 0<a.rate<=1000 and 0<a.seconds<=60 and a.grace>=15 and 0<a.threads<=128 and a.timeout>0;run(a)
