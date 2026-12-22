#ifndef FONT_H
#define FONT_H

#include <stdint.h>
#define TEXT_LIMIT 64
/* 1: XCOM V2.6 on Chinese Windows (GBK). 0: UTF-8 sender. Rebuild after changing. */
#define SERIAL_GBK 1
typedef struct {
    uint16_t columns[TEXT_LIMIT][16];
    int count;
} Text;

void font_default(Text *text);
int font_message(Text *text, const uint8_t *bytes, unsigned length);

#endif
