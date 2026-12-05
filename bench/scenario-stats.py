#!/usr/bin/env python3
"""Estadísticas de un escenario del banco (carpeta con scenario.json y students.json): grupos por asignatura, demanda,
estudiantes por grupo y franjas distintas por asignatura. Sirve para juzgar si el catálogo sintético es verosímil.

  python3 bench/scenario-stats.py bench/lab-runs/pico-1205/real-esc
"""
import json,sys,statistics as st
from collections import Counter
d=sys.argv[1]
sc=json.load(open(d+'/scenario.json'))
stu=[{'courses':x['eligible_courses'],'id':x['student_id']} for x in json.load(open(d+'/students.json')) if x['student_id'].startswith('est-')]; print("estudiantes",len(stu),"cursos",len(sc['courses']),"grupos",len(sc['sections']))
dem=Counter(); 
for s in stu:
    for c in s['courses']: dem[c]+=1
g=Counter(s['course'] for s in sc['sections'])
openg=Counter(s['course'] for s in sc['sections'] if s['available']>0)
cap=Counter(); 
for s in sc['sections']: cap[s['course']]+=s['capacity']
gs=sorted(g.values())
def pc(v,q): return v[min(len(v)-1,int(q*len(v)))]
print("grupos por curso: min %d p25 %d p50 %d p75 %d p90 %d p95 %d p99 %d max %d media %.1f"%(gs[0],pc(gs,.25),pc(gs,.5),pc(gs,.75),pc(gs,.9),pc(gs,.95),pc(gs,.99),gs[-1],st.mean(gs)))
for t in (8,12,20,30,50,100): print(f"  cursos con > {t} grupos: {sum(1 for x in gs if x>t)}  (grupos: {sum(x for x in gs if x>t)} de {sum(gs)})")
ds=sorted(dem[c] for c in g)
print("demanda por curso: min %d p50 %d p90 %d p99 %d max %d"%(ds[0],pc(ds,.5),pc(ds,.9),pc(ds,.99),ds[-1]))
caps=[s['capacity'] for s in sc['sections']]; print("capacidad por grupo: ",sorted(set(caps)), "media %.1f"%st.mean(caps))
print("estudiantes por grupo (demanda/grupos): p50 %.1f p90 %.1f max %.1f"%tuple(sorted(dem[c]/g[c] for c in g)[i] for i in (len(g)//2,int(.9*len(g)),len(g)-1)))
print("cupo total / demanda por curso: p50 %.2f"%sorted(cap[c]/max(dem[c],1) for c in g)[len(g)//2])
top=sorted(g,key=lambda c:-g[c])[:12]
print("top cursos:",[(c,g[c],dem[c],sc['courses'][0]) if False else (c,g[c],dem[c]) for c in top])
# distinct slot patterns per course
pat={}
for s in sc['sections']:
    pat.setdefault(s['course'],[]).append(tuple((x['day'],x['start'],x['end']) for x in s['slots']))
r=[(len(set(v)),len(v)) for v in pat.values()]
big=[x for x in r if x[1]>20]
print("cursos >20 grupos: franjas distintas / grupos (media): %.1f / %.1f"%(st.mean(a for a,b in big),st.mean(b for a,b in big)) if big else "")
big=[x for x in r if x[1]>=65]; print("cursos >=65 grupos:",len(big),"distintas/grupos:",[(a,b) for a,b in big][:10])
# overall students per group: total seats
print("estudiantes totales", len(stu), "inscripciones", sum(dem.values()))
