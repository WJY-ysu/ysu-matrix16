#include "font.h"
#include "glyphs.h"
#if SERIAL_GBK
#include "font/gbk.inc"
#else
#include "font/packed.inc"
#endif

#define COUNT(a) (sizeof(a)/sizeof((a)[0]))
#define QUESTION ('?' - ' ')

void font_default(Text *text)
{
    int i,x;
    text->count = GLYPH_COUNT;
    for (i=0; i<GLYPH_COUNT; ++i)
        for (x=0; x<16; ++x)
            text->columns[i][x] = glyph_column(i,x);
}

/* Rank of a set bit in the selected font's dense character region. */
static unsigned lookup_han(unsigned slot)
{
    unsigned i, index = 95 + COUNT(extra_codes);
    unsigned byte = slot/8, bit = 1u << (slot%8);
    if (byte >= COUNT(han_mask) || !(han_mask[byte] & bit)) return QUESTION;
    for (i=0; i<=byte; ++i) {
        unsigned b = han_mask[i];
        if (i == byte) b &= bit-1;
        b = b - ((b >> 1) & 0x55);
        b = (b & 0x33) + ((b >> 2) & 0x33);
        index += (b + (b >> 4)) & 15;
    }
    return index;
}

static unsigned lookup(unsigned code)
{
    unsigned i;
    if (code >= 32 && code <= 126) return code - 32;
#if SERIAL_GBK
    /* GB2312 Han rows of GBK, 94 printable cells per row. Other GBK
       ideographs and punctuation are keyed directly in extra_codes. */
    if (code >= 0xb0a1 && code <= 0xf7fe && (code & 255) >= 0xa1)
        return lookup_han(((code>>8)-0xb0)*94 + (code&255)-0xa1);
#else
    if (code == 0x2764) code = 0x2665;
    if (code >= 0x4e00 && code < 0xa000) return lookup_han(code-0x4e00);
#endif
    for (i=0; i<COUNT(extra_codes); ++i)
        if (extra_codes[i] == code) return 95+i;
#if SERIAL_GBK
    if (code >= 0xa3a1 && code <= 0xa3fe) return code - 0xa3a1 + 1;
#else
    if (code >= 0xff01 && code <= 0xff5e) return code - 0xff01 + 1;
#endif
    return QUESTION;
}

/* Decode from the nearest block boundary. Column bit 0 is at the top. */
static void unpack(unsigned index, uint16_t *out)
{
    const uint8_t *p = compressed + block_offsets[index/GLYPHS_PER_BLOCK];
    unsigned target = index % GLYPHS_PER_BLOCK;
    uint32_t state = p[0] | (p[1]<<8) | (p[2]<<16) | ((uint32_t)p[3]<<24);
    unsigned n,x,y,older,above,row;
    p += 4;
    for (x=0; x<16; ++x) out[x]=0;
    for (n=0; n<=target; ++n) {
        older = above = 0;
        for (y=0; y<11; ++y) {
            row = 0;
            for (x=0; x<11; ++x) {
                unsigned ctx = (((row<<2)>>x)&3) |
                    ((((above<<1)>>x)&15)<<2) | ((((older<<1)>>x)&7)<<6);
                unsigned zero = zero_count[ctx], r = state & 255;
                if (r < zero) state = (state>>8)*zero + r;
                else {
                    state = (state>>8)*(256-zero) + r-zero;
                    row |= 1u<<x;
                    if (n == target) out[x+2] |= 1u<<(y+2);
                }
                if (state < (1u<<23)) state = (state<<8) | *p++;
            }
            older=above;
            above=row;
        }
    }
}

#if SERIAL_GBK
static unsigned next_code(const uint8_t *bytes, unsigned length, unsigned *pos)
{
    unsigned lead = bytes[(*pos)++], trail;
    if (lead < 128) return lead;
    if (lead < 0x81 || lead > 0xfe || *pos == length) return '?';
    trail = bytes[*pos];
    if (trail < 0x40 || trail == 0x7f || trail > 0xfe) return '?';
    ++*pos;
    if (lead == 0xa1 && trail == 0xa1) return ' ';
    return (lead << 8) | trail;
}
#else
/* Consume one Unicode scalar, using one '?' for an unsupported character. */
static unsigned next_code(const uint8_t *bytes, unsigned length, unsigned *pos)
{
    unsigned lead=bytes[(*pos)++], code, need, minimum;
    if (lead < 128) return lead;
    if (lead < 0xc2 || lead > 0xf4) return '?';
    if (lead < 0xe0) { need=1; code=lead&31; minimum=128; }
    else if (lead < 0xf0) { need=2; code=lead&15; minimum=2048; }
    else { need=3; code=lead&7; minimum=65536; }
    while (need--) {
        if (*pos>=length || (bytes[*pos]&0xc0)!=0x80) return '?';
        code=(code<<6) | (bytes[(*pos)++]&63);
    }
    if (code<minimum || (code>=0xd800 && code<=0xdfff) || code>0x10ffff) return '?';
    return code;
}
#endif

int font_message(Text *text, const uint8_t *bytes, unsigned length)
{
    unsigned pos=0;
    int count=0, visible=0;
    while (pos<length) {
        unsigned code = next_code(bytes,length,&pos);
        if (code<32 || code==127) continue;
#if !SERIAL_GBK
        if (code==0xfeff || code==0xfe0f) continue;
        if (code==0x3000) code=' ';
#endif
        if (count==TEXT_LIMIT) return 0;
        if (code!=' ') visible=1;
        unpack(lookup(code),text->columns[count++]);
    }
    text->count=count;
    return visible;
}
