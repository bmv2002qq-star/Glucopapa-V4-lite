"""Independent Gauss-Legendre oracle for invented multi-event IOB histories."""
import math
import random
from pathlib import Path
import sys

def rule(n):
    result=[]
    for j in range(1,n//2+1):
        x=math.cos(math.pi*(j-.25)/(n+.5))
        for _ in range(20):
            old, pn=1.,x
            for k in range(2,n+1):
                old,pn=pn,((2*k-1)*x*pn-(k-1)*old)/k
            derivative=n*(x*pn-old)/(x*x-1)
            step=pn/derivative
            x-=step
            if abs(step)<2e-16:
                break
        w=2/((1-x*x)*derivative*derivative)
        result.extend(((x,w),(-x,w)))
    return result

RULE=rule(32)
def integral(fn,a,b):
    center=(a+b)/2
    half=(b-a)/2
    return half*math.fsum(w*fn(center+half*x) for x,w in RULE)

def oracle(rows,d,p):
    tau=p*(1-p/d)/(1-2*p/d)
    def rate(t):return t*(d-t)*math.exp(-t/tau)
    full=integral(rate,0,d)
    return tuple(math.fsum(
        qty*(integral(rate,age,d) if which==0 else rate(age))/full
        for status,age,qty in rows if status=="RAPID" and age<d
    ) for which in (0,1))

rng=random.Random(83048)
inputs=[];expected=[]
for i in range(48):
    d=(300,360,420,480)[i%4]
    p=(50,75,100,120)[(i//4)%4]
    if i==44:
        p=d*(1-math.sqrt(.5))
    rows=[("BASAL",.125,2.5),("VOIDED",.25,1.0),("RAPID",d,1.25),("RAPID",d+.25,.25)]
    rows+= [("RAPID",rng.randrange(1,d*8)/8,rng.randrange(1,52)/16)
             for _ in range(64 if i==47 else 2+i%8)]
    expected.append((i,*oracle(rows,d,p)))
    inputs.extend((i,d,p,j,*row) for j,row in enumerate(rows))
out=Path(sys.argv[1]);out.mkdir(parents=True,exist_ok=True)
def table(path,rows):
    path.write_text(''.join('\t'.join(map(str,r))+'\n' for r in rows))
table(out/"batch.tsv",inputs)
table(out/"expected.tsv",expected)
