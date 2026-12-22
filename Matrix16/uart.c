#include "uart.h"

#define REG(addr) (*(volatile uint32_t *)(addr))
#define RCC_APB2ENR REG(0x40021018u)
#define GPIOA_CRH   REG(0x40010804u)
#define GPIOA_BSRR  REG(0x40010810u)
#define USART1_SR   REG(0x40013800u)
#define USART1_DR   REG(0x40013804u)
#define USART1_BRR  REG(0x40013808u)
#define USART1_CR1  REG(0x4001380cu)
#define NVIC_ISER1  REG(0xe000e104u)

#define SLOTS 9u /* eight complete messages and one being received */
#define GAP_MS 100u

typedef struct {
    uint8_t data[UART_LINE_BYTES];
    unsigned length;
} Line;

static volatile Line lines[SLOTS];
static volatile unsigned head,tail;
static unsigned used, idle, discard;
static volatile unsigned quiet_ms;
static UartLineFilter line_filter;

void uart_init(UartLineFilter filter)
{
    line_filter=filter;
    RCC_APB2ENR |= (1u<<14) | (1u<<2);
    GPIOA_BSRR = 1u<<10; /* PA10 RX, pull up an unplugged input */
    GPIOA_CRH = (GPIOA_CRH & ~0xff0u) | 0x8a0u; /* PA9 TX, PA10 RX */
    USART1_BRR = 69; /* 8 MHz APB2 / 115200, rounded */
    USART1_CR1 = (1u<<13) | (1u<<5) | (1u<<3) | (1u<<2);
    NVIC_ISER1 = 1u<<(37-32);
}

/* Reply only on request. RX interrupts stay enabled throughout. */
void uart_status(unsigned breath, unsigned scroll, unsigned mask)
{
    unsigned i, values=(breath<<16)|scroll;
    uint8_t line[12];
    line[0]='@'; line[1]='M';
    for (i=0; i<8; ++i) {
        line[9-i]="0123456789ABCDEF"[values&15];
        values>>=4;
    }
    line[10]='0'+mask; line[11]='\n';
    for (i=0; i<sizeof(line); ++i) {
        while (!(USART1_SR & (1u<<7))) {}
        USART1_DR=line[i];
    }
}

/* Both IRQs use the same preemption priority. Publish only complete lines. */
static void finish(void)
{
    unsigned next = (head+1)%SLOTS;
    /* Commands must still work when the display is busy or the queue is full. */
    if (used && !discard && !(line_filter && line_filter(lines[head].data,used))
        && next!=tail) {
        lines[head].length=used;
        head=next;
    }
    used=idle=discard=0;
}

void uart_tick_ms(void)
{
    if (quiet_ms) --quiet_ms;
    if (idle && --idle==0) finish();
}

int uart_quiet(void) { return quiet_ms==0; }

void USART1_IRQHandler(void)
{
    unsigned sr=USART1_SR;
    uint8_t c=(uint8_t)USART1_DR;
    quiet_ms=300; /* Defer flash activity until after a burst of input. */
    if (sr & 15u) { discard=1; idle=GAP_MS; return; }
    if (!(sr & (1u<<5))) return;
    if (c=='\r' || c=='\n') { finish(); return; }
    idle=GAP_MS;
    if (used==UART_LINE_BYTES) discard=1;
    else lines[head].data[used++]=c;
}

unsigned uart_read_line(uint8_t *out)
{
    unsigned i,len;
    if (head==tail) return 0;
    len=lines[tail].length;
    for (i=0; i<len; ++i) out[i]=lines[tail].data[i];
    tail=(tail+1)%SLOTS;
    return len;
}
