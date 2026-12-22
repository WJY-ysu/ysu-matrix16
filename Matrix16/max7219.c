#include "max7219.h"
#include "delay.h"
#include <stdint.h>

/* Right header, USB down: PB9, PB8, PB7 follow the panel IN order. */
#define DIN 9u
#define CS  8u
#define CLK 7u
#define REG(addr) (*(volatile uint32_t *)(addr))
#define GPIOB_CRL REG(0x40010c00u)
#define GPIOB_CRH REG(0x40010c04u)
#define BSRR REG(0x40010c10u)
#define HIGH(pin) (BSRR = 1u << (pin))
#define LOW(pin)  (BSRR = 1u << ((pin)+16u))

/* LED side, as photographed: M1 M2 on top, M3 M4 below. */
static const uint8_t quadrant[4] = {0,1,2,3}; /* TL TR BL BR */
enum { SWAP_XY=1, FLIP_X=2, FLIP_Y=4, ROT_180=FLIP_X|FLIP_Y };
static const uint8_t orientation[4] = {ROT_180,ROT_180,ROT_180,ROT_180};
static uint8_t frame[4][8];

static void output(unsigned pin)
{
    volatile uint32_t *config=pin<8u ? &GPIOB_CRL : &GPIOB_CRH;
    unsigned shift=4u*(pin & 7u);
    *config=(*config & ~(15u<<shift)) | (2u<<shift);
}

static void send_word(unsigned word)
{
    unsigned mask;
    for(mask=0x8000; mask; mask>>=1) {
        if(word & mask) HIGH(DIN); else LOW(DIN);
        HIGH(CLK);
        LOW(CLK);
    }
}

/* A single LOAD edge latches all four words. */
static void write_chain(unsigned reg, unsigned value, int use_frame)
{
    int m;
    LOW(CS);
    for(m=3; m>=0; --m)
        send_word((reg<<8) | (use_frame ? frame[m][reg-1] : value));
    HIGH(CS);
}

void max7219_init(void)
{
    REG(0x40021018u) |= 1u<<3; /* RCC APB2 GPIOB */
    HIGH(CS); LOW(CLK); LOW(DIN);
    output(CS); output(CLK); output(DIN);
    delay_ms(100);
    write_chain(0x0f,0,0); /* test off */
    write_chain(0x0c,0,0); /* shutdown */
    write_chain(0x09,0,0); /* no decode */
    write_chain(0x0b,7,0); /* scan all digits */
}

void max7219_set_brightness(unsigned level)
{
    write_chain(0x0a, level > 15u ? 15u : level, 0);
}

void max7219_plot(int x, int y)
{
    unsigned m, flags;
    if (x < 0 || x >= MATRIX_SIZE || y < 0 || y >= MATRIX_SIZE) return;
    m = quadrant[(y / 8) * 2 + x / 8];
    flags = orientation[m];
    x %= 8;
    y %= 8;
    if (flags & SWAP_XY) { int tmp = x; x = y; y = tmp; }
    if (flags & FLIP_X) x = 7 - x;
    if (flags & FLIP_Y) y = 7 - y;
    frame[m][y] |= 0x80u >> x;
}

void max7219_clear(void)
{
    unsigned m,y;
    for(m=0;m<4;m++) for(y=0;y<8;y++) frame[m][y]=0;
}

void max7219_present(unsigned level)
{
    unsigned reg;
    /* Blank while replacing the eight rows, so adjacent glyphs never mix. */
    write_chain(0x0c,0,0);
    max7219_set_brightness(level);
    for(reg=1;reg<=8;reg++) write_chain(reg,0,1);
    write_chain(0x0c,1,0);
}
