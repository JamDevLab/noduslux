idf_component_register(
    SRCS "main.c" "proto.c" "link_uart.c" "link_ble.c" "cmd_wifi.c" "cmd_net.c" "cmd_ota.c"
    INCLUDE_DIRS "."
    REQUIRES nvs_flash esp_wifi esp_netif esp_event esp_timer esp_driver_uart bt esp_app_format app_update mbedtls lwip
)
