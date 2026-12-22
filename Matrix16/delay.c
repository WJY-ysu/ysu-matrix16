#include "delay.h"

static volatile uint32_t ticks;

void delay_init(void)
{
    *(volatile uint32_t *)0xe000e014u = 8000000u / 1000u - 1u;
    *(volatile uint32_t *)0xe000e018u = 0;
    *(volatile uint32_t *)0xe000e010u = 7; /* core clock, IRQ, enable */
}

void delay_tick(void) { ++ticks; }
uint32_t delay_now(void) { return ticks; }

void delay_ms(unsigned ms)
{
    uint32_t start=ticks;
    while (ticks-start<ms) __wfi();
}
