// USB link: UART0, which the DevKit's USB bridge (CP2102 or CH340) connects to the USB-C port.
#include "driver/uart.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "nodus.h"

#define PORT UART_NUM_0

static void uart_task(void *arg) {
    static line_buffer_t lb;
    uint8_t buf[128];
    for (;;) {
        int n = uart_read_bytes(PORT, buf, sizeof buf, pdMS_TO_TICKS(100));
        if (n > 0) line_feed(&lb, LINK_UART, buf, (size_t)n);
    }
}

void uart_link_start(void) {
    const uart_config_t cfg = {
        .baud_rate = 115200,
        .data_bits = UART_DATA_8_BITS,
        .parity = UART_PARITY_DISABLE,
        .stop_bits = UART_STOP_BITS_1,
        .flow_ctrl = UART_HW_FLOWCTRL_DISABLE,
        .source_clk = UART_SCLK_DEFAULT,
    };
    ESP_ERROR_CHECK(uart_driver_install(PORT, 2048, 2048, 0, NULL, 0));
    ESP_ERROR_CHECK(uart_param_config(PORT, &cfg));
    xTaskCreate(uart_task, "nodus_uart", 4096, NULL, 6, NULL);
}

void uart_link_write(const char *data, size_t len) { uart_write_bytes(PORT, data, len); }
