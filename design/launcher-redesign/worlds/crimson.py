from pix import *
S='#22091a #3d0d22 #6b1527 #a02a2c #cf4a34 #ee7a45 #f8a860'.split()
sky=L(); bands(sky,S,[46,80,108,130,146,158])
sky.disc(112,136,40,'#f49a58'); sky.disc(112,136,36,'#ffc67c'); sky.disc(112,136,30,'#ffe3ae')
for y,g in((140,2),(148,3),(157,4)): sky.r(70,y,90,g,'#ee7a45')      # sun cut by haze
R=random.Random(4)
for i in range(46): sky.p(R.randint(0,W),int(R.random()**1.6*84),'#c9767a' if i%3 else '#ffd9b8')
cloud=L(848)
for q in(0,424):
    cumulus(cloud,20+q,84,92,('#e5674a','#9c2c35','#5d1529'),light=-1,seed=3)
    cumulus(cloud,196+q,64,70,('#c24a42','#7c2030','#4a1026'),light=-1,seed=8)
    cumulus(cloud,330+q,98,64,('#ee7a45','#b03a35','#6b1527'),light=-1,seed=12)
    strips(cloud,130+q,104,120,'#8a2430',5); strips(cloud,262+q,40,90,'#4d1026',6,3)
far=L(); mountain(far,[(0,150),(30,128),(58,146),(150,150),(196,112),(222,128),(262,76),(296,116),(322,102),(368,142),(424,130)],('#b43a34','#83232f','#571629','#45102a'),light=-1,seed=5,snow=('#ffb087','#a6433f'),snowline=13,foot=182)
far.r(0,166,W,30,'#83232f')
for x in range(0,W): 
    h=[0,1,3,2,4,2,1,3,5,3,1,0,2][(x//2)%13]; far.r(x,164-h,1,8+h,'#571629')
mid=L(); mid.r(0,172,W,30,'#c4463a')                                 # lake
for y,x,w in((173,60,110),(175,78,74),(178,88,48),(181,84,60),(185,96,36)): mid.r(x,y,w,1 if y<176 else 2,'#ffc67c')
R=random.Random(9)
for _ in range(60): mid.r(R.randint(0,W),R.randint(174,196),R.randint(4,22),1,R.choice(['#8f2632','#a8332f','#e0653f']))
for x in range(196,424): mid.r(x,max(163,190-int((x-196)**.72*1.5))+(x//3)%2,1,40,'#3d0f22')   # right shore
for x,h in((238,16),(247,25),(258,34),(267,27),(279,22),(290,31),(300,28),(310,36),(322,30),(338,38),(352,28),(366,36),(378,28),(392,40),(408,32),(420,26)): pine(mid,x,166,h,('#7a2030','#3d0f22','#230817'),seed=2)
near=L(); ys=ridge([(0,176),(44,186),(96,200),(424,206)],1.5,3); fill(near,ys,'#26081a')
for i,(x,h) in enumerate([(4,64),(18,46),(31,78),(47,52),(60,38),(74,28),(88,20)]): pine(near,x,ys[x]+3,h,('#5d1529','#2f0b1d','#19050f'),seed=5+i)
for i,(x,h) in enumerate([(352,26),(364,40),(377,58),(392,46),(405,70),(420,54)]): pine(near,x,206,h,('#5d1529','#2f0b1d','#19050f'),seed=9+i)
gr=L(); g=ground(gr,190,('#a8333a','#5a1428','#1e0713','#2c0a1a','#160510'))
tufts(gr,g,['#a8333a','#7a1f31','#5a1428'],seed=4,dens=.55,skip=(150,262))
save('crimson',dict(sky=sky,cloud=cloud,far=far,mid=mid,near=near,ground=gr),dict(shimmer=[70,174,90,12],shimmerCol='#ffe3ae',stars='#ffd9b8',mote=None))
