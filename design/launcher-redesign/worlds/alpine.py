"""Shared alpine shapes for night + frost: ribbed snow peak, layered fir, lens cloud. Light from the left."""
from pix import *
def wob(n,R,amp,lo=3,hi=7):
    o=[]
    while len(o)<n: o+=[R.randint(-amp,amp)]*R.randint(lo,hi)
    return o
def peak(l,px,py,a,b,foot,snow,rock,seed=1,line=.5,ribs=((.3,.12),(.62,.3)),pw=1.12,lean=0,sl=(),sr=()):
    """a/b = run per row left/right. ribs=(position 0..1 on the face, start depth 0..1). snow=(lit,half,shade) rock=(lit,shade,deep). sl/sr=shoulders [(depth 0..1, extra run px)] left/right."""
    R=random.Random(seed); D=foot-py; el=wob(D,R,1); er=wob(D,R,1); sp=wob(D,R,2,4,9); rw=wob(D,R,1,2,5); s=0
    fing=[[R.uniform(-.16,.2) for _ in range(9)] for _ in range(2)]
    for t in range(D):
        v=t/D; k=t**pw/ max(1,D**(pw-1)); wl=a*k+min(t,1)*(1+el[t]); wr=b*k+min(t,1)*(1+er[t])
        wl+=sum(e*min(1,max(0,(v-q)/.07)) for q,e in sl); wr+=sum(e*min(1,max(0,(v-q)/.07)) for q,e in sr); sx=px+lean*t+sp[t]*min(1,t/12)
        for x in range(int(px-wl),int(px+wr)+1):
            left=x<sx; u=(sx-x)/max(1,sx-px+wl) if left else (x-sx)/max(1,px+wr-sx); uu=u+rw[t]*.012
            if left:                                   # lit face, narrow shadows fall on the right of every rib
                lit=True; half=False
                for q,st in ribs:
                    if v>st:
                        g=(v-st)*.34+.02
                        if q-g<uu<q: lit=False
                        elif q-g*1.5<uu<=q-g: half=True
            else:                                      # shaded face, thin lit slivers where a rib turns to the light
                lit=False; half=False
                for q,st in ribs:
                    if v>st+.06 and q<uu<q+min(.09,(v-st)*.22): half=True
            i=min(8,int(u*8.99)); f=u*8.99-i; lim=line+fing[0 if left else 1][i]-abs(f-.5)*.3
            c=(snow[0] if lit and not half else snow[1] if half else snow[2]) if v<lim else (rock[0] if lit or half else rock[1])
            if v>=lim and not lit and not half and v>lim+.22: c=rock[2]
            l.p(x,py+t,c)
def fir(l,x,y,h,cols,seed=0,snow=None,wide=.25):
    """cols=(lit,body,dark). Overlapping skirts drawn bottom up, each with drooping uneven tips; snow=(lit,shade) lies on the skirts."""
    R=random.Random(seed*97+x); n=max(4,int(h/8.5)); l.r(x-(h>60),y-4,2+(h>60),6,cols[2]); top=y-h
    l.r(x,top-1,1,4,cols[1])
    for i in range(n-1,-1,-1):
        y0=top+int((h-5)*(i/n)**1.05); y1=top+int((h-5)*((i+1)/n)**1.05)+max(2,h//22); hw=max(1,(i+1)/n*h*wide*R.uniform(.88,1.12)); hh=y1-y0
        tl=hw+R.choice([0,1,2])*(h>40); tr=hw+R.choice([0,1,2])*(h>40); tooth=0; run=0
        for dx in range(-int(tl),int(tr)+1):
            if run<=0: run=R.randint(2,4); tooth=R.randint(0,max(1,hh//4))
            run-=1; e=abs(dx)/max(1,(tl if dx<0 else tr)); up=y0+int(hh*e**.75*.86); lo=y1-tooth+int(e*1.5)
            if lo<=up: lo=up+1
            for yy in range(up,lo):
                q=(yy-up)/max(1,lo-up); c=cols[1]
                if yy>=lo-max(1,hh//5): c=cols[2]
                elif dx<-tl*.12 and q<.55: c=cols[0]
                elif dx>tr*.35: c=cols[2]
                l.p(x+dx,yy,c)
            if snow and hh>3:
                d=max(1,int(hh*.36))+(tooth>0)
                if dx>tr*.25: d=max(1,d-1)
                for yy in range(up,min(lo-1,up+d)): l.p(x+dx,yy,snow[0] if dx<=tr*.1 else snow[1])
def lens(l,x,y,w,h,cols,seed=1):
    """long thin cloud: rows of runs with stepped ends. cols=(top edge,body,under)"""
    R=random.Random(seed); m=int(h*.55); L0=R.uniform(.3,.6)
    for k in range(h):
        t=(1-(m-k)/max(1,m)*.75) if k<m else 1-(k-m)/max(1,h-m)*.6; ww=int(w*t); xx=x+int((w-ww)*L0)+R.randint(-3,3)
        c=cols[0] if k<max(1,h//4) else cols[2] if k>=h-max(1,h//3) else cols[1]
        l.r(xx,y+k,ww,1,c)
        if k==m: 
            l.r(xx-R.randint(10,18),y+k,R.randint(5,8),1,cols[1]); l.r(xx+ww+3,y+k,R.randint(8,18),1,cols[1])
        if k<m and k>=max(1,h//4):                     # lit top follows the steps
            l.r(xx,y+k,max(2,w//9),1,cols[0]); l.r(xx+ww-w//14,y+k,w//14,1,cols[0])
