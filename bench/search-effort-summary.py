#!/usr/bin/env python3
"""Resume la salida de `sched.simulation.SearchEffort` (un .tsv por escenario): nodos y tiempo del solver por solicitud,
por tipo (/combinations con y sin avoid, /alternatives), por candidatos abiertos y por el curso con más grupos.

  python3 bench/search-effort-summary.py esfuerzo-sintetico.tsv esfuerzo-real.tsv
"""
import sys, csv, statistics as st


def load(p):
    r=list(csv.DictReader(open(p),delimiter='\t'))
    for x in r:
        for k in x:
            if k!='tipo': x[k]=int(x[k])
    return r
def pct(v,q):
    v=sorted(v); return v[min(len(v)-1,int(q*len(v)))]
def line(name,rows):
    if not rows: return
    n=[x['nodos'] for x in rows]; t=[x['us_solver'] for x in rows]; tt=[x['us_total'] for x in rows]
    print(f"| {name} | {len(rows)} | {st.mean(x['candidatos'] for x in rows):.0f} | {st.mean(n):.0f} | {pct(n,.5)} | {pct(n,.99)} | {max(n)} | {st.mean(t):.0f} | {pct(t,.5)} | {pct(t,.99)} | {max(t)} | {st.mean(tt):.0f} | {sum(1 for x in rows if not x['completa'] and x['nodos']>=0)} |")
for p in sys.argv[1:]:
    r=[x for x in load(p) if x['nodos']>=0]
    print("##",p, len(r))
    print("| grupo | n | cand. medios | nodos medio | nodos p50 | p99 | max | us solver medio | p50 | p99 | max | us total medio | incompletas |\n|---|---|---|---|---|---|---|---|---|---|---|---|---|")
    line('todas',r)
    for k,nm in (('C','/combinations'),('A','/alternatives')):
        line(nm,[x for x in r if x['tipo']==k])
    line('/comb sin avoid',[x for x in r if x['tipo']=='C' and not x['avoid']])
    line('/comb con avoid',[x for x in r if x['tipo']=='C' and x['avoid']])
    line('/alt',[x for x in r if x['tipo']=='A'])
    print()
    print("por candidatos abiertos (todas)")
    print("| candidatos | n | us solver medio | p99 | nodos medio | % del tiempo solver total |\n|---|---|---|---|---|---|")
    tot=sum(x['us_solver'] for x in r)
    edges=[0,25,50,100,200,300,400,600,10**9]
    for a,b in zip(edges,edges[1:]):
        rr=[x for x in r if a<=x['candidatos']<b]
        if rr: print(f"| {a}-{b-1 if b<10**9 else '+'} | {len(rr)} | {st.mean(x['us_solver'] for x in rr):.0f} | {pct([x['us_solver'] for x in rr],.99)} | {st.mean(x['nodos'] for x in rr):.0f} | {100*sum(x['us_solver'] for x in rr)/tot:.1f} |")
    print()
    print("por max grupos de un curso pedido")
    print("| max grupos | n | us solver medio | nodos medio | % tiempo |\n|---|---|---|---|---|")
    for a,b in zip([0,9,17,33,65],[9,17,33,65,10**9]):
        rr=[x for x in r if a<=x['max_grupos_curso']<b]
        if rr: print(f"| {a}-{b-1 if b<10**9 else '+'} | {len(rr)} | {st.mean(x['us_solver'] for x in rr):.0f} | {st.mean(x['nodos'] for x in rr):.0f} | {100*sum(x['us_solver'] for x in rr)/tot:.1f} |")
    # relation: time per node vs candidates; time vs candidates^2
    import math
    # fraction of requests with nodes<=cursos+? (nodes ~ courses => no backtracking)
    print("\nsolicitudes con nodos <= cursos+1 (casi sin retroceso): %.1f%%"%(100*sum(1 for x in r if x['nodos']<=x['cursos']+1)/len(r)))
    top=sorted(r,key=lambda x:-x['us_solver'])[:5]
    print("top 5 lentas:",[(x['tipo'],x['cursos'],x['candidatos'],x['max_grupos_curso'],x['avoid'],x['nodos'],x['us_solver']) for x in top])
    topn=sorted(r,key=lambda x:-x['nodos'])[:5]
    print("top 5 nodos:",[(x['tipo'],x['cursos'],x['candidatos'],x['max_grupos_curso'],x['avoid'],x['nodos'],x['us_solver']) for x in topn])
    print()
