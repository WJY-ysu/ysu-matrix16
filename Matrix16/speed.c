#include "speed.h"
#include "settings.h"
#include "uart.h"

static volatile unsigned breath_ms, scroll_ms, modes, pending, query;
static volatile int save_failed; /* Inspect in Keil if flash is protected. */

void speed_init(void)
{
    unsigned b=DEFAULT_BREATH_MS, s=DEFAULT_SCROLL_MS;
    settings_load(&b,&s);
    breath_ms=b;
    scroll_ms=s & 1023u;
    modes=MODE_ALL ^ (s>>10);
}

/* Main loop only. Snapshot both values together, never erase in an ISR. */
void speed_service(void)
{
    unsigned b,s,m,reply,save;
    if (!pending && !query) return;
    __disable_irq();
    b=breath_ms;
    s=scroll_ms;
    m=modes;
    reply=query;
    query=0;
    save=pending && uart_quiet();
    if (save) pending=0;
    __enable_irq();
    if (reply) uart_status(b,s,m);
    if (save) save_failed=!settings_save(b,s | ((m^MODE_ALL)<<10));
}

unsigned speed_breath_ms(void) { return breath_ms; }
unsigned speed_scroll_ms(void) { return scroll_ms; }
unsigned display_modes(void) { return modes; }

int speed_command(const volatile uint8_t *data, unsigned length)
{
    unsigned key, i, ms = 0;
    if (length < 2 || data[0] != '#') return 0;
    key = data[1];
    if (key == 'Q' && length == 2) {
        query=1;
        return 1;
    }
    if (key == 'M' && length >= 3 && data[2]=='=') {
        if (length==4 && data[3]>='0' && data[3]<='7') {
            modes=data[3]-'0';
            pending=1;
        }
        return 1;
    }
    if (key == 'R' && length == 2) {
        breath_ms = DEFAULT_BREATH_MS;
        scroll_ms = DEFAULT_SCROLL_MS;
        pending = 1;
        return 1;
    }
    if ((key != 'B' && key != 'S') || length < 3 || data[2] != '=') return 0;

    /* Consume invalid settings without showing them or changing the speed.
       Five digits bound both the parsing time and the accumulator. */
    if (length > 8) return 1;
    for (i = 3; i < length; ++i) {
        unsigned digit = data[i] - '0';
        if (digit > 9) return 1;
        ms = 10 * ms + digit;
    }
    if (key == 'B') {
        if (ms < BREATH_MIN || ms > BREATH_MAX) return 1;
        breath_ms = ms;
    } else {
        if (ms < SCROLL_MIN || ms > SCROLL_MAX) return 1;
        scroll_ms = ms;
    }
    pending = 1;
    return 1;
}
