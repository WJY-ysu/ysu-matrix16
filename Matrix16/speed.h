#ifndef SPEED_H
#define SPEED_H

#include <stdint.h>

#define DEFAULT_BREATH_MS 1000u
#define DEFAULT_SCROLL_MS 60u
#define BREATH_MIN 100u
#define BREATH_MAX 10000u
#define SCROLL_MIN 10u
#define SCROLL_MAX 1000u
#define MODE_ALL 7u /* bits 0,1,2: breathe, scroll left, scroll down */

void speed_init(void);
void speed_service(void);

/* Line filter for #B=ms, #S=ms, #R, #M=mask and #Q. */
int speed_command(const volatile uint8_t *data, unsigned length);
unsigned speed_breath_ms(void);
unsigned speed_scroll_ms(void);
unsigned display_modes(void);

#endif
