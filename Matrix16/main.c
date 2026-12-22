#include "max7219.h"
#include "effects.h"
#include "uart.h"
#include "delay.h"
#include "speed.h"

#define CALIBRATION_ONLY 0

void SystemInit(void)
{
    /* Use the reset HSI (8 MHz) and the vector table in internal flash. */
    *(volatile uint32_t *)0xe000ed08u = 0x08000000u;
}

void SysTick_Handler(void)
{
    delay_tick();
    uart_tick_ms();
}

int main(void)
{
    delay_init();
    max7219_init();
#if CALIBRATION_ONLY
    for (;;) effects_calibration();
#else
    {
        static Text motto, message;
        static uint8_t line[UART_LINE_BYTES];
        int playing=0;
        unsigned len;
        speed_init();
        uart_init(speed_command);
        font_default(&motto);
        effects_start(&motto,delay_now());
        for (;;) {
            speed_service();
            if (!playing && display_modes() && (len=uart_read_line(line))!=0) {
                if (font_message(&message,line,len)) {
                    playing=1;
                    effects_start(&message,delay_now());
                }
            }
            if (effects_update(delay_now())) {
                playing=0;
                effects_start(&motto,delay_now());
                continue;
            }
            __wfi();
        }
    }
#endif
}
