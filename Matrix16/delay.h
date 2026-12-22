#ifndef DELAY_H
#define DELAY_H
#include <stdint.h>

void delay_init(void);
void delay_tick(void);
uint32_t delay_now(void);
void delay_ms(unsigned ms);

#endif
