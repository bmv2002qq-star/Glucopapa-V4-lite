import math, random, sys
from pathlib import Path
rng=random.Random(140433)
def make():
    batches=[
        [(0,0,15,30,45),(0,90,30,60,120)],
        [(40,0,15,30,45),(25,0,30,60,120)],
        [(25,5,15,30,45),(0,30,30,60,120),(42,480,60,90,180)],
        [(35,10**6,20,40,80),(20,10**5,45,90,180)],
    ]
    for i in range(48):
        batch=[]
        for j in range(128 if i==47 else 2+i%9):
            d=sorted(rng.sample(range(8,401),3))
            batch.append((rng.randrange(0,501)/8, rng.randrange(0,4201)/8,*d))
        batches.append(batch)
    return batches
def integrate(f,a,b,n=300):
    if a>=b:return 0.
    h=(b-a)/n
    return h/3*(f(a)+f(b)+4*math.fsum(f(a+k*h) for k in range(1,n,2))+2*math.fsum(f(a+k*h) for k in range(2,n,2)))
def gamma_rate(x):return x*math.exp(-x)
def loop_rate(x):return min(x/.15,1.,(1-x)/.5)
def gamma_tail(x):
    if x>=50:return 0.
    return integrate(gamma_rate,x,50,4800)
def loop_tail(x):
    if x>=1:return 0.
    return sum(integrate(loop_rate,max(x,l),h,10) for l,h in ((0,.15),(.15,.5),(.5,1)))/integrate_loop_norm
integrate_loop_norm=sum(integrate(loop_rate,l,h,10) for l,h in ((0,.15),(.15,.5),(.5,1)))
def root(fn,hi):
    lo=0.
    for _ in range(52):
        mi=(lo+hi)/2
        if fn(mi)>.05:lo=mi
        else:hi=mi
    return (lo+hi)/2
batches=make()
root_dir=Path(sys.argv[1])
root_dir.mkdir(parents=True,exist_ok=True)
(root_dir/'inputs.tsv').write_text(''.join('\t'.join(map(str,(i,'id%03d'%j,*entry)))+'\n' for i,b in enumerate(batches) for j,entry in enumerate(b)))
g95=root(gamma_tail,30.); l95=root(loop_tail,1.)
out=[]
for index,batch in enumerate(batches):
    row=[index,math.fsum(x[0] for x in batch)]
    for tail,t95 in ((gamma_tail,g95),(loop_tail,l95)):
        row.extend(math.fsum(a*tail(t/d[c]*t95) for a,t,*d in batch) for c in range(3))
    out.append('\t'.join(str(x) for x in row))
(root_dir/'expected.tsv').write_text('\n'.join(out)+'\n')
