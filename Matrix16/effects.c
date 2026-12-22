#include "effects.h"
#include "max7219.h"
#include "delay.h"
#include "speed.h"

#define PLAIN_MS 500u
#define PITCH 18
#define NORMAL_LEVEL 1u

enum Phase { BREATH, LEFT, DOWN, DONE };
static const uint8_t levels[] = {
    0,0,1,1,2,3,4,5,6,7,8,9,10,9,8,7,6,5,4,3,2,1,1,0,0
};
static const Text *current;
static enum Phase phase;
static unsigned step;
static uint32_t due;
static unsigned active_modes=MODE_ALL;

static void draw_glyph(const uint16_t *columns, int left, int top)
{
    int x,y;
    for (x=0; x<16; ++x)
        for (y=0; y<16; ++y)
            if (columns[x] & (1u<<y)) max7219_plot(left+x,top+y);
}

void effects_plain(const Text *text)
{
    int i;
    for (i=0; i<text->count; ++i) {
        max7219_clear();
        draw_glyph(text->columns[i],0,0);
        max7219_present(NORMAL_LEVEL);
        delay_ms(PLAIN_MS);
    }
}

void effects_start(const Text *text, uint32_t now)
{
    current=text;
    phase=BREATH;
    step=0;
    due=now;
}

static void scroll_frame(int distance)
{
    int i;
    max7219_clear();
    for (i=0; i<current->count; ++i) {
        int offset=MATRIX_SIZE-distance+i*PITCH;
        if (offset>=MATRIX_SIZE) break;
        if (offset<=-MATRIX_SIZE) continue;
        if (phase==LEFT) draw_glyph(current->columns[i],offset,0);
        else draw_glyph(current->columns[i],0,-offset);
    }
    max7219_present(NORMAL_LEVEL);
}

/* One update at a time. The main loop can replace a default pass at any point. */
int effects_update(uint32_t now)
{
    unsigned modes=display_modes();
    if (active_modes!=modes) {
        active_modes=modes;
        if (!modes) {
            max7219_clear();
            max7219_present(0);
        }
        effects_start(current,now);
    }
    if (!modes) return 0;
    if ((int32_t)(now-due)<0) return 0;
    while (phase!=DONE && !(modes & (1u<<phase))) ++phase;
    if (phase==DONE) return 1;
    if (phase==BREATH) {
        unsigned slot=step%sizeof(levels);
        unsigned period=speed_breath_ms();
        if (!slot) {
            max7219_clear();
            draw_glyph(current->columns[step/sizeof(levels)],0,0);
            max7219_present(levels[0]);
        } else if (levels[slot]!=levels[slot-1]) {
            max7219_set_brightness(levels[slot]);
        }
        /* Difference of consecutive deadlines keeps fractional ms across slots. */
        due=now+((slot+1)*period)/sizeof(levels)-(slot*period)/sizeof(levels);
        if (++step==current->count*sizeof(levels)) {
            step=0;
            phase=LEFT;
        }
    } else {
        scroll_frame((int)++step);
        due=now+speed_scroll_ms();
        if ((int)step==(current->count-1)*PITCH+2*MATRIX_SIZE) {
            step=0;
            phase=(phase==LEFT) ? DOWN : DONE;
        }
    }
    return 0;
}

void effects_calibration(void)
{
    static const uint8_t letter[8] = {0x7c,0x40,0x40,0x78,0x40,0x40,0,0};
    static const uint16_t arrow[16] = {
        0xc000,0xc180,0x03c0,0x07e0,0x0ff0,0x1ff8,0x3ffc,0x7ffe,
        0x03c0,0x03c0,0x03c0,0x03c0,0x03c0,0x03c0,0x03c0,0
    };
    int m, x, y, left, top;
    max7219_clear();
    for (m = 0; m < 4; ++m) {
        left = (m % 2) * 8;
        top = (m / 2) * 8;
        for (y = 0; y < 8; ++y)
            for (x = 0; x < 8; ++x)
                if (letter[y] & (0x80u >> x)) max7219_plot(left + x, top + y);
        for (x = 0; x <= m; ++x) max7219_plot(left + 2 * x, top + 7);
    }
    max7219_present(NORMAL_LEVEL);
    delay_ms(5000);
    max7219_clear();
    for (y = 0; y < 16; ++y)
        for (x = 0; x < 16; ++x)
            if (arrow[y] & (0x8000u >> x)) max7219_plot(x, y);
    max7219_present(NORMAL_LEVEL);
    delay_ms(5000);
}
