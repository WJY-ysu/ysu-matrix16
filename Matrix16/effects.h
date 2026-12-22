#ifndef EFFECTS_H
#define EFFECTS_H
#include "font.h"

void effects_start(const Text *text, uint32_t now);
int effects_update(uint32_t now); /* 1 after the final frame has expired */
void effects_plain(const Text *text);
void effects_calibration(void);

#endif
