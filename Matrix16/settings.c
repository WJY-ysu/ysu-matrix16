#include "settings.h"
#include "speed.h"
#include <stdint.h>

/* Each 16-byte record holds a sequence, two intervals and a format tag,
   followed by their bitwise complements. Program the final word last.
   Erased or partly programmed bits cannot form a valid complementary pair. */
#define BASE 0x0800f800u
#define PAGE 1024u
#define WORDS 8u
#define SLOTS (PAGE / (WORDS * 2u))
#define TAG 0x5311u
#define SLOT(i) ((volatile uint16_t *)BASE + (i)*WORDS)
#define REG(a) (*(volatile uint32_t *)(a))
#define KEYR REG(0x40022004u)
#define SR   REG(0x4002200cu)
#define CR   REG(0x40022010u)
#define AR   REG(0x40022014u)
#define LOCK 0x80u
#define ERRORS 0x14u

/* Refuse to erase if a later project edit expands the application too far. */
extern const uint8_t Load$$LR$$LR_IROM1$$Limit[];
static unsigned latest;

static int blank(volatile const uint16_t *p, unsigned words)
{
    while (words--) if (*p++ != 0xffffu) return 0;
    return 1;
}

static int valid(volatile const uint16_t *p)
{
    unsigned i;
    unsigned interval=p[2]&1023u;
    if (p[3]!=TAG || p[1]<BREATH_MIN || p[1]>BREATH_MAX ||
        p[2]>0x1fff || interval<SCROLL_MIN || interval>SCROLL_MAX) return 0;
    for (i=0; i<4; ++i)
        if ((p[i]^p[i+4])!=0xffffu) return 0;
    return 1;
}

void settings_load(unsigned *breath, unsigned *scroll)
{
    unsigned i;
    latest=2*SLOTS; /* no committed record */
    for (i=0; i<2*SLOTS; ++i) {
        volatile const uint16_t *p=SLOT(i);
        if (!valid(p)) continue;
        /* At most 128 records coexist, including across sequence wrap. */
        if (latest==2*SLOTS || (int16_t)(p[0]-SLOT(latest)[0])>0) {
            latest=i;
            *breath=p[1];
            *scroll=p[2];
        }
    }
}

static int completed(void)
{
    while (SR & 1u) {}
    return !(SR & ERRORS);
}

int settings_save(unsigned breath, unsigned scroll)
{
    unsigned i, next=0;
    uint16_t data[4];
    volatile uint16_t *p;
    int ok=0;
    if ((uintptr_t)Load$$LR$$LR_IROM1$$Limit > BASE) return 0;
    data[0]=0;
    if (latest<2*SLOTS) {
        p=SLOT(latest);
        if (p[1]==breath && p[2]==scroll) return 1;
        data[0]=(uint16_t)(p[0]+1);
        next=latest+1;
    } else if (breath==DEFAULT_BREATH_MS && scroll==DEFAULT_SCROLL_MS) {
        return 1;
    }
    data[1]=(uint16_t)breath;
    data[2]=(uint16_t)scroll;
    data[3]=TAG;
    /* Skip torn records. Erase only the page opposite the newest record. */
    while (next%SLOTS && !blank(SLOT(next),WORDS)) ++next;
    next%=2*SLOTS;
    p=SLOT(next);
    if (SR & 1u) return 0;
    if (CR & LOCK) {
        KEYR=0x45670123u;
        KEYR=0xcdef89abu;
        if (CR & LOCK) return 0;
    }
    SR=ERRORS | 0x20u;
    if (!(next%SLOTS) && !blank(p,PAGE/2)) {
        CR=2u; /* PER */
        AR=(uint32_t)p;
        CR=2u | 0x40u; /* STRT */
        if (!completed() || !blank(p,PAGE/2)) goto done;
    }
    CR=1u; /* PG, half-word writes on STM32F1 */
    for (i=0; i<WORDS; ++i) {
        uint16_t value=data[i%4];
        if (i>=4) value=(uint16_t)~value;
        if (value==0xffffu) continue;
        p[i]=value;
        if (!completed() || p[i]!=value) goto done;
    }
    latest=next;
    ok=1;
done:
    CR=LOCK;
    return ok;
}
