from unicorn import *
from unicorn.arm_const import *
from pathlib import Path
import struct,re,io,zipfile,sys
from fontTools.ttLib import TTFont
# Run after a full Keil build. WFI is resumed manually with simulated interrupts.
root=Path(__file__).resolve().parents[1]
gbk = bool(re.search(r'^#define SERIAL_GBK +1\b',(root/'font.h').read_text(),re.M))
encoding = 'gbk' if gbk else 'utf8'
print('Testing',encoding,flush=True)
txt=(root/'glyphs.h').read_text(encoding='ascii').split('static const uint8_t glyphs[][32] = {')[1].split('};')[0]
data=bytes(int(h,16) for h in re.findall('0x([0-9A-Fa-f]{2})',txt))
motto=[{(x,y) for x in range(16) for y in range(16) if data[i*32+16*(y//8)+x]&(1<<(y%8))} for i in range(10)]
u=Uc(UC_ARCH_ARM,UC_MODE_THUMB|UC_MODE_MCLASS)
for start,size in [(0x08000000,65536),(0x20000000,0x5000),(0x40010000,0x13000),(0xe000e000,0x1000)]: u.mem_map(start,size)
STORE=0x0800f800
u.mem_write(STORE,b'\xff'*2048)
base=0
for line in (root/'Objects/Matrix16.hex').read_text().splitlines():
    rec=bytes.fromhex(line[1:])
    assert sum(rec)%256==0
    a=int.from_bytes(rec[1:3],'big')
    if rec[3]==4: base=int.from_bytes(rec[4:-1],'big')<<16
    if rec[3]==0:
        assert 0x08000000<=base+a and base+a+rec[0]<=STORE
        u.mem_write(base+a,rec[4:-1])
def rd(a):return int.from_bytes(u.mem_read(a,4),'little')
def wr(a,v):u.mem_write(a,struct.pack('<I',v))
sym={k:int(v,16) for k,v in re.findall(r'^    (\w+) +(0x[0-9a-f]+) +(?:Data|Thumb Code)',(root/'Listings/Matrix16.map').read_text(errors='ignore'),re.M)}
sp,pc=struct.unpack('<II',u.mem_read(0x08000000,8))
u.reg_write(UC_ARM_REG_SP,sp)
initial_cpu=u.context_save()
# Model single-bank F1 flash control and check every write in the actual HEX.
# Operations finish immediately here; real erase/program latency is not modeled.
KEY,SR,CR,AR=0x40022004,0x4002200c,0x40022010,0x40022014
wr(CR,128)
programmed,erased=[],[]
def flash_ctrl(u,access,a,size,v,user):
    if a==KEY and v==0xcdef89ab:
        assert rd(KEY)==0x45670123
        wr(CR,0)
    if a==CR:
        assert not rd(CR)&128
        if v&64:
            page=rd(AR)
            assert v==66 and rd(CR)==2 and page in (STORE,STORE+1024)
            erased.append(page)
            u.mem_write(page,b'\xff'*1024)
def flash_status(u,access,a,size,v,user):
    wr(SR,0)
def program(u,access,a,size,v,user):
    assert STORE<=a<STORE+2048 and size==2 and a%2==0 and rd(CR)==1
    assert u.mem_read(a,2)==b'\xff\xff'
    programmed.append(a)
u.hook_add(UC_HOOK_MEM_WRITE,flash_ctrl,begin=KEY,end=AR)
u.hook_add(UC_HOOK_MEM_READ,flash_status,begin=SR,end=SR)
u.hook_add(UC_HOOK_MEM_WRITE,program,begin=0x08000000,end=STORE+2047)
state=0
bits=[]
chips=[[0]*16 for i in range(4)]
frames=[]
DIN,CS,CLK=1<<9,1<<8,1<<7
def write(u,access,a,size,v,user):
    global state,bits
    assert (v|(v>>16))&0xffff&~(DIN|CS|CLK)==0
    prev=state
    state=(state|(v&65535))&~(v>>16)
    rise=state&~prev
    if rise&CLK:
        assert not state&CS
        bits.append(int(bool(state&DIN)))
    if rise&CS and bits:
        assert len(bits)==64,len(bits)
        for m in range(4):
            i=16*(3-m)
            w=int(''.join(map(str,bits[i:i+16])),2)
            reg=w>>8
            chips[m][reg]=w&255
        bits=[]
        assert len({c[10] for c in chips})==1
        if reg==12 and chips[0][12]:
            pixels=set()
            for m,c in enumerate(chips):
                assert c[15]==0 and c[11]==7 and c[9]==0 and c[12]==1
                for y in range(8):
                    for x in range(8):
                        if c[8-y]&(1<<x): pixels.add((8*(m%2)+x,8*(m//2)+y))
            frames.append((pixels,[(rd(sym['ticks']),chips[0][10])]))
        if reg==10 and chips[0][12]:frames[-1][1].append((rd(sym['ticks']),chips[0][10]))
u.hook_add(UC_HOOK_MEM_WRITE,write,begin=0x40010c10,end=0x40010c13)
tx=bytearray()
def transmit(u,access,a,size,v,user):
    tx.append(v&255)
u.hook_add(UC_HOOK_MEM_WRITE,transmit,begin=0x40013804,end=0x40013807)
def call(addr):
    ctx=u.context_save()
    u.reg_write(UC_ARM_REG_LR,0x08010001)
    u.emu_start(addr,0x08010000,count=64000000)
    assert u.reg_read(UC_ARM_REG_PC)==0x08010000
    result=u.reg_read(UC_ARM_REG_R0)
    u.context_restore(ctx)
    return result
def resume():
    global pc
    u.emu_start(pc,0,count=15000000)
    pc=u.reg_read(UC_ARM_REG_PC)|1
    assert u.mem_read(pc-3,2)==b'\x30\xbf',hex(pc)
def tick(ms=1):
    if ms>1:
        # Leap across idle time, never skip a receive timeout or a pending save.
        while ms>1 and rd(sym['quiet_ms']):
            tick()
            ms-=1
        wr(sym['ticks'],rd(sym['ticks'])+ms-1)
    call(rd(0x8000000+15*4))
    resume()
def send(t):
    for b in (t if isinstance(t,bytes) else t.encode(encoding)):
        wr(0x40013800,160);wr(0x40013804,b)
        call(rd(0x8000000+(16+37)*4))
    resume()
def advance():
    tick(rd(sym['due'])-rd(sym['ticks']))
def check(glyphs, breath=1000, scroll=60, mask=7):
    steps=(len(glyphs)-1)*18+32
    ref=glyphs[:] if mask&1 else []
    breathing=len(ref)
    for axis in range(2):
        if not (mask & (2<<axis)): continue
        for k in range(1,steps+1):
            frame=set()
            for i,g in enumerate(glyphs):
                for x,y in g:
                    if axis==0:x+=16+i*18-k
                    else:y+=k-16-i*18
                    if 0<=x<16 and 0<=y<16:frame.add((x,y))
            ref.append(frame)
    while len(frames)<=len(ref):advance()
    for n,g in enumerate(ref):
        actual,trace=frames[n]
        assert actual==g,(n,actual^g)
        assert [v for t,v in trace]==(list(range(11))+list(range(9,-1,-1)) if n<breathing else [1])
        assert frames[n+1][1][0][0]-trace[0][0]==(breath if n<breathing else scroll)
    del frames[:len(ref)]
    print('PASS:',len(ref),'frames',len(glyphs),'glyphs',flush=True)
# Set the reset input modes so stray pin changes are observable.
for reg in (0x40010800,0x40010c00,0x40010c04):wr(reg,0x44444444)
resume()
assert rd(0xe000e014)==7999 and rd(0xe000e010)==7
tick(100)
assert rd(0x40013808)==69 and rd(0x4001380c)==0x202c and rd(0xe000e104)==32
assert rd(0x40010804)&0xff0==0x8a0
assert rd(0x40021018)&0x400c==0x400c
assert rd(0x40010c00)==0x24444444 and rd(0x40010c04)==0x44444422
assert rd(0x40010800)==0x44444444
print('PASS: PB9 DIN, PB8 CS, PB7 CLK, PA4/5/7 untouched, PA9/10 USART1',flush=True)
check(motto)
assert frames[0][0]==motto[0]
for _ in range(258):advance()
frames.clear()
def fontref(c):
    g=strike[cmap[ord(c)]]
    m=g.metrics
    l=max(0,min(11-m.width,m.horiBearingX+(12-m.horiAdvance)//2))+2
    t=max(0,min(11-m.height,9-m.horiBearingY))+2
    return {(x+l,y+t) for y in range(m.height) for x in range(m.width) if g.getRow(y)[x//8] & (128>>(x%8))}
archive=zipfile.ZipFile(sys.argv[1])
font=TTFont(io.BytesIO(archive.read('fusion-pixel-12px-monospaced-zh_hans.ms.bitmap.ttf')))
cmap=font.getBestCmap()
strike=font['EBDT'].strikeData[0]
send('你好A1!\r\n')
assert len(frames)==1
send('山，b\n')
send(b'\x81\r\n' if gbk else '🌞\r\n')
check(list(map(fontref,'你好A1!')))
check(list(map(fontref,'山，b')))
check([fontref('?')])
assert frames[0][0]==motto[0]
frames.clear()
# Exact XCOM V2.6 text box bytes, with the "send newline" option.
sample='欢迎来到燕山大学2026！'
xcom=bytes.fromhex('BB B6 D3 AD C0 B4 B5 BD D1 E0 C9 BD B4 F3 D1 A7 32 30 32 36 A3 A1')
assert xcom==sample.encode('gbk')
send((xcom if gbk else sample.encode('utf8'))+b'\r\n')
check(list(map(fontref,sample)))
assert frames[0][0]==motto[0]
send('世界')
for i in range(99):tick()
assert len(frames)==1
tick()
assert len(frames)==2
del frames[0]
check(list(map(fontref,'世界')))
assert frames[0][0]==motto[0]
send('x'*65+'\n'+'测'*100+'\r\n'+'测'*130+'\r\n')
# At two bytes per character the 100-character line fits the UART queue.
# Give the main loop a wakeup for each line rejected by the text decoder.
for _ in range(3): tick()
assert rd(sym['head'])==rd(sym['tail'])
assert len(frames)==1

# Control lines never enter the text queue. Check limits, fractional slots,
# CRLF and idle framing, and an ordinary message beginning with '#'.
def speeds():
    return rd(sym['breath_ms']),rd(sym['scroll_ms'])
assert speeds()==(1000,60)
send('#B=10000\r\n#S=1000\n')
assert speeds()==(10000,1000)
send('#B=100\n#S=10\n')
assert speeds()==(100,10)
send('#B=99\n#B=10001\n#S=9\n#S=1001\n#B=\n#S=-2\n#S=12x\n#B=900000\n')
assert speeds()==(100,10) and len(frames)==1 and rd(sym['head'])==rd(sym['tail'])
send('#B=777')
for _ in range(99): tick()
assert speeds()==(100,10)
tick()
assert speeds()==(777,10)
frames.clear()
send('#1\n')
send('好\r\n#S=31\r\n')
check(list(map(fontref,'#1')),777,31)
check([fontref('好')],777,31)
assert frames[0][0]==motto[0]
for _ in range(25): advance()
assert frames[1][0]==motto[1] and frames[1][1][0][0]-frames[0][1][0][0]==777

# The active slot finishes normally. New settings affect the next slot,
# even with all eight pending text slots occupied.
frames.clear()
send('A\n')
send('B\nC\nD\nE\nF\nG\nH\nI\n')
send('#B=500\n#S=20\n')
assert speeds()==(500,20) and len(frames)==1
advance()
assert rd(sym['due'])-rd(sym['ticks'])==20
for _ in range(24): advance()
assert len(frames)==2 and frames[1][1][0][0]-frames[0][1][0][0]==777//25+24*20
send('#R\r\n')
assert speeds()==(1000,60)
advance()
assert frames[-1][1][0][0]-frames[-2][1][0][0]==20
assert rd(sym['due'])-rd(sym['ticks'])==60
for _ in range(63): advance()
assert frames[-1][0]==fontref('B')
frames[:]=frames[-1:]
for c in 'BCDEFGHI': check([fontref(c)])
assert frames[0][0]==motto[0] and rd(sym['head'])==rd(sym['tail'])
print('PASS: speed commands, invalid values, full queue, mid-pass changes, default reset')

send('好'*64+'\n')
assert len(frames)==2 and frames[1][0]==fontref('好')
print('PASS: queue, idle timeout, fallback, 64 chars, overflow, return to motto',flush=True)
chars=''.join((root/'font/characters.txt').read_text(encoding='utf8').splitlines())
if gbk:
    chars=''.join(c for c in chars if c.encode('gbk','ignore'))
for i in range(0,len(chars),64):
    group=chars[i:i+64]
    raw=group.encode(encoding)
    u.mem_write(sym['line'],raw)
    for reg,v in zip([UC_ARM_REG_R0,UC_ARM_REG_R1,UC_ARM_REG_R2],[sym['message'],sym['line'],len(raw)]):u.reg_write(reg,v)
    assert call(sym['font_message'])==1
    for j,c in enumerate(group):
        cols=struct.unpack('<16H',u.mem_read(sym['message']+j*32,32))
        actual={(x,y) for x,col in enumerate(cols) for y in range(16) if col & (1<<y)}
        assert fontref(c)==actual,(c,j,i,actual^fontref(c))
print('PASS: decoded and verified',len(chars),'glyphs against original font')

def reboot():
    global pc,state,bits
    u.context_restore(initial_cpu)
    u.mem_write(0x20000000,bytes(0x5000))
    u.mem_write(0x40010000,bytes(0x13000))
    u.mem_write(0xe000e000,bytes(0x1000))
    wr(CR,128)
    pc=rd(0x08000004)
    frames.clear()
    state,bits=0,[]
    resume()
    tick(100)
    if rd(sym['modes'])&1: assert frames[0][0]==motto[0]

u.mem_write(STORE,b'\xff'*2048)
programmed.clear()
erased.clear()
reboot()
assert speeds()==(1000,60)
send('#B=575\n#S=27\r\n')
tick(299)
assert not programmed and speeds()==(575,27)
tick()
# Sequence 0 has complement 0xffff, so one halfword needs no programming.
assert len(programmed)==7 and not erased and rd(CR)==128
reboot()
assert speeds()==(575,27)
check(motto,575,27)
send('#S=27\n#B=575\n#S=0\n')
tick(300)
assert len(programmed)==7
send('#B=800\n')
tick(300)
assert len(programmed)==15
image=bytes(u.mem_read(STORE,2048))
for written in range(0,16,2):
    u.mem_write(STORE,image[:16+written]+b'\xff'*(2048-16-written))
    reboot()
    assert speeds()==(575,27)
send('#S=50\n')
tick(300)
assert programmed[-1]==STORE+46  # torn slot skipped
reboot()
assert speeds()==(575,50)
u.mem_write(STORE,image)
reboot()
assert speeds()==(800,27)
send('#R\n')
tick(300)
reboot()
assert speeds()==(1000,60)

def record(seq,b,s):
    words=[seq,b,s,0x5311]
    return struct.pack('<8H',*words,*(x^65535 for x in words))
# Both pages full. Keep the previous page intact during erase and commit,
# including at the 16-bit sequence wrap and across interrupted erasure.
full=b''.join(record(65536-128+i,500+i,60) for i in range(128))
u.mem_write(STORE,full)
reboot()
assert speeds()==(627,60)
send('#S=42\n')
tick(300)
assert erased==[STORE] and u.mem_read(STORE+1024,1024)==full[1024:]
wrapped=bytes(u.mem_read(STORE,2048))
reboot()
assert speeds()==(627,42)
for partial in [b'\xff'*500+full[500:], b'\xff'*1024+full[1024:],
                wrapped[:14]+b'\xff\xff'+wrapped[16:]]:
    u.mem_write(STORE,partial)
    reboot()
    assert speeds()==(627,60)
# Old firmware bytes, a bad tag and out-of-range values are never settings.
u.mem_write(STORE,record(7,0,30)+record(8,500,0)+b'\x42'*2016)
reboot()
assert speeds()==(1000,60)
send('#S=21\n')
tick(300)
reboot()
assert speeds()==(1000,21)
print('PASS: persistent settings, reset, duplicate suppression, interrupted writes/erase, page and sequence wrap')
assert rd(sym['modes'])==7
for mask in range(8):
    tx.clear()
    send('#B=500\r\n#S=30\r\n#M=%d\r\n#Q\r\n'%mask)
    assert tx==b'@M01F4001E'+str(mask).encode()+b'\n',tx
    tick(300)
    reboot()
    assert rd(sym['modes'])==mask and speeds()==(500,30)
    send('#M=8\n#M=11\n#M=\n#R\n')
    assert rd(sym['modes'])==mask and speeds()==(1000,60)
    if mask:
        frames.clear()
        send('你好\n')
        check(list(map(fontref,'你好')),mask=mask)
    else:
        send('A\n')
        tick(500)
        assert len(frames)==1 and not frames[0][0]
        send('#M=1\n')
        assert frames[-1][0]==fontref('A')
print('PASS: mode masks 0..7, reboot, blank and resume, UART state reply')

# Replay the Android app's speed preset, automatic readbacks and breath switch
# during the same GBK message. Neither the text nor the next queue slot may change.
reboot()
frames.clear()
send('你好\r\n')
assert frames[0][0]==fontref('你')
original=bytes(u.mem_read(sym['message'],64))
slot=rd(sym['head'])
def app_control(commands,reply):
    tx.clear()
    send(commands)
    send('#Q\r\n')
    assert tx==reply,tx
    assert rd(sym['head'])==rd(sym['tail'])==slot
    assert bytes(u.mem_read(sym['message'],64))==original
app_control('#B=2000\r\n#S=120\r\n',b'@M07D000787\n')
assert len(frames)==1
app_control('#M=6\r\n',b'@M07D000786\n')
assert len(frames)==2
frames.clear()
app_control('#M=7\r\n',b'@M07D000787\n')
check(list(map(fontref,'你好')),2000,120,7)
assert frames[0][0]==motto[0] and rd(sym['head'])==rd(sym['tail'])==slot
print('PASS: Android speed + breath off/on + #Q preserve the message, no commands displayed')

