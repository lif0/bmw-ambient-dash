from struct import unpack_from
from zipfile import ZipFile
from pathlib import Path
src=Path(__file__).with_name('services-gt6.jar')
def read_config(data):
    def u32(offset): return unpack_from('<I',data,offset)[0]
    def u16(offset): return unpack_from('<H',data,offset)[0]
    def leb(offset):
        v=0
        for n in range(5):
            b=data[offset+n]
            v|=(b&127)<<(n*7)
            if b<128:return v,offset+n+1
        raise ValueError()
    nstrings,strings,ntypes,types,_,_,_,_,nm,methods,nc,classes=unpack_from('<12I',data,56)
    def string(i):
        _,s=leb(u32(strings+4*i))
        return data[s:data.index(0,s)].decode(errors='replace')
    def typ(i): return string(u32(types+4*i))
    def method(i): return string(u32(methods+8*i+4))
    for k in range(nc):
        base=classes+32*k
        if typ(u32(base))!='Lcom/android/server/alarm/AlarmManagerService;':continue
        pos=u32(base+24); counts=[]
        for _ in range(4):
            count,pos=leb(pos);counts.append(count)
        for _ in range(2*sum(counts[:2])): _,pos=leb(pos)
        for count in counts[2:]:
            m=0
            for _ in range(count):
                dm,pos=leb(pos); flags,pos=leb(pos);code,pos=leb(pos);m+=dm
                if method(m)!='onStart' or not code: continue
                n=u32(code+12); p=code+16; tokens=[]
                for j in range(n-2):
                    ix=p+2*j; op=data[ix]
                    if op in (0x1a,0x1b):
                        idx=u16(ix+2) if op==0x1a else u32(ix+2)
                        if idx<nstrings:
                            s=string(idx)
                            if s and len(s)<90:tokens.append((j,s))
                    elif op in range(0x6e,0x73):
                        idx=u16(ix+2)
                        if idx<nm:
                            name=method(idx)
                            if name in ('get','getString','setTimeZoneImpl','getDefault','getTimeZone','getInt','getCountry'):tokens.append((j,name+'()'))
                print([x for x in tokens if x[1].lower().find('zone')>=0 or 'shanghai' in x[1].lower() or 'persist' in x[1] or '.config.' in x[1]])
                for i,item in enumerate(tokens):
                    if item[1]=='setTimeZoneImpl()': print('Timezone input:',tokens[max(0,i-8):i+1])
with ZipFile(src) as z:
    for s in z.namelist():
        if s.endswith('.dex'):read_config(z.read(s))
