#ifndef UART_H
#define UART_H

#include <stdint.h>

/* Return nonzero to consume a control line before it enters the text queue. */
typedef int (*UartLineFilter)(const volatile uint8_t *data, unsigned length);
void uart_init(UartLineFilter filter);
void uart_tick_ms(void);
int uart_quiet(void);
void uart_status(unsigned breath, unsigned scroll, unsigned mask);
unsigned uart_read_line(uint8_t *out);
#define UART_LINE_BYTES 256u

#endif
