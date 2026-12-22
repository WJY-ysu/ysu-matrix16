"""Export the actual precomputed GBK font and the original motto into the APK."""
import re,struct,pathlib
root=pathlib.Path(__file__).resolve().parent
fw=root.parent/'Matrix16'
data=(fw/'font/gbk.inc').read_text('ascii')
def arr(name):
    return bytes_or_words(data.split(' '+name+'[] = {')[1].split('};')[0])
def bytes_or_words(s): return list(map(int,re.findall(r'\d+',s)))
group=int(re.search(r'GLYPHS_PER_BLOCK (\d+)',data)[1])
codes=list(range(32,127))+arr('extra_codes')
for i,b in enumerate(arr('han_mask')):
    for k in range(8):
        if b>>k&1:
            a,t=divmod(i*8+k,94)
            codes.append(((a+176)<<8)+161+t)
blob=bytes(arr('compressed'))
freq=arr('zero_count')
offsets=arr('block_offsets')
rows={}
for index,gb in enumerate(codes):
    c=gb.to_bytes(2 if gb>127 else 1,'big').decode('gbk')
    if not index%group:
        p=offsets[index//group]
        state=int.from_bytes(blob[p:p+4],'little')
        p+=4
    prev=older=0
    pix=[0]*16
    for y in range(11):
        row=0
        for x in range(11):
            ctx=((row<<2>>x)&3)|((prev<<1>>x)&15)<<2|((older<<1>>x)&7)<<6
            zero=freq[ctx]
            q,r=divmod(state,256)
            if r<zero:state=q*zero+r
            else:
                state=q*(256-zero)+r-zero
                row|=1<<x
            if state<1<<23:
                state=state*256+blob[p]
                p+=1
        older,prev=prev,row
        pix[y+2]=row<<2
    rows[c]=(gb,pix)
for cp in range(0xff01,0xff5f):
    c=chr(cp)
    if c not in rows:
        alias=chr(cp-0xfee0)
        rows[c]=(ord(alias),rows[alias][1])
rows['　']=(32,[0]*16)
orig=(fw/'glyphs.h').read_text('ascii').split('static const uint8_t glyphs[][32] = {')[1].split('};')[0]
raw=bytes(int(h,16) for h in re.findall('0x([0-9A-Fa-f]{2})',orig))
assert len(raw)==320 and len(set(codes))==len(codes)
with (root/'assets/led.bin').open('wb') as f:
    for i in range(10):
        for y in range(16):
            f.write(struct.pack('>H',sum(((raw[i*32+y//8*16+x]>>(y%8))&1)<<x for x in range(16))))
    f.write(struct.pack('>H',len(rows)))
    for c,(gb,pix) in sorted(rows.items()):f.write(struct.pack('>HH16H',ord(c),gb,*pix))
for file in (fw/'font').glob('*.txt'):
    if file.name!='characters.txt':(root/'assets'/file.name).write_bytes(file.read_bytes())
print('GBK characters:',len(codes),'including aliases:',len(rows))
