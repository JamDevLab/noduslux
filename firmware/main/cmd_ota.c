// Firmware update through the protocol (BLE or USB without a reset into the ROM bootloader).
// The new image goes into the other app slot; the old one stays bootable until esp_ota_end has checked the new one.
#include <stdio.h>
#include <string.h>

#include "esp_ota_ops.h"
#include "esp_system.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "mbedtls/base64.h"
#include "nodus.h"

static esp_ota_handle_t handle;
static const esp_partition_t *target;
static size_t expected, written;
static long next_seq;
static bool active;

static void abort_update(void) {
    if (active) esp_ota_abort(handle);
    active = false;
}

void cmd_ota_begin(nodus_link_t link, long id, const char *request) {
    abort_update();
    long size = json_int(request, "size", 0);
    target = esp_ota_get_next_update_partition(NULL);
    if (!target || size <= 0 || (size_t)size > target->size) {
        reply_error(link, id, "bad_args");
        return;
    }
    if (esp_ota_begin(target, (size_t)size, &handle) != ESP_OK) {  // erases what the image needs
        reply_error(link, id, "failed");
        return;
    }
    active = true;
    expected = (size_t)size;
    written = 0;
    next_seq = 0;
    char extra[48];
    snprintf(extra, sizeof extra, ",\"chunk\":%d", NODUS_OTA_CHUNK);
    reply_ok(link, id, extra);
}

void cmd_ota_data(nodus_link_t link, long id, const char *request) {
    static char b64[NODUS_LINE_MAX];
    static uint8_t raw[NODUS_OTA_CHUNK + 4];
    long seq = json_int(request, "seq", -1);
    if (!active) {
        reply_error(link, id, "not_started");
        return;
    }
    if (seq == next_seq - 1) {  // the app resent a chunk whose reply got lost
        reply_ok(link, id, NULL);
        return;
    }
    size_t n = 0;
    if (seq != next_seq || !json_str(request, "d", b64, sizeof b64) ||
        mbedtls_base64_decode(raw, sizeof raw, &n, (const unsigned char *)b64, strlen(b64)) != 0 || n == 0 ||
        n > NODUS_OTA_CHUNK || written + n > expected) {
        reply_error(link, id, "bad_args");
        return;
    }
    if (esp_ota_write(handle, raw, n) != ESP_OK) {
        abort_update();
        reply_error(link, id, "failed");
        return;
    }
    written += n;
    next_seq++;
    reply_ok(link, id, NULL);
}

void cmd_ota_end(nodus_link_t link, long id) {
    if (!active || written != expected) {
        abort_update();
        reply_error(link, id, "bad_args");
        return;
    }
    active = false;
    if (esp_ota_end(handle) != ESP_OK) {  // checks the image and its SHA-256
        reply_error(link, id, "invalid_image");
        return;
    }
    if (esp_ota_set_boot_partition(target) != ESP_OK) {
        reply_error(link, id, "failed");
        return;
    }
    reply_ok(link, id, NULL);
    vTaskDelay(pdMS_TO_TICKS(500));  // let the reply leave over BLE before the restart
    esp_restart();
}

void cmd_ota_abort(nodus_link_t link, long id) {
    abort_update();
    reply_ok(link, id, NULL);
}
