#ifndef SETTINGS_H
#define SETTINGS_H

/* Scroll word: interval in bits 0..9, disabled effects in bits 10..12.
   Older speed-only records have those bits clear, so all effects are on. */
void settings_load(unsigned *breath, unsigned *scroll);
int settings_save(unsigned breath, unsigned scroll);

#endif
