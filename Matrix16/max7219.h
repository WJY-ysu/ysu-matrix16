#ifndef MAX7219_H
#define MAX7219_H

#define MATRIX_SIZE 16

void max7219_init(void);
void max7219_set_brightness(unsigned level); /* 0 (dim) to 15 (bright) */

/* Draw into RAM, then present once. Origin is the top left on the LED side. */
void max7219_clear(void);
void max7219_plot(int x, int y); /* Ignore pixels outside the screen. */
void max7219_present(unsigned level);

#endif
