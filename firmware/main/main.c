// NodusLux module: answers the app over USB serial and Bluetooth LE (protocol/README.md).
// Diagnosis only: nothing runs without a request, and the test access point switches itself off.
#include <stdio.h>
#include <string.h>

#include "esp_app_desc.h"
#include "esp_log.h"
#include "esp_mac.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/semphr.h"
#include "freertos/task.h"
#include "nodus.h"
#include "nvs.h"
#include "nvs_flash.h"

typedef struct {
    nodus_link_t link;
    char line[NODUS_LINE_MAX];
} request_t;

static QueueHandle_t requests;
static SemaphoreHandle_t send_lock;
static volatile bool worker_busy;
static volatile bool stop_flag;
static uint8_t mac[6];
static char user_name[25];  // set by the user (`name`), empty = default

static void load_name(void) {
    nvs_handle_t h;
    size_t len = sizeof user_name;
    user_name[0] = '\0';
    if (nvs_open("nodus", NVS_READONLY, &h) != ESP_OK) return;
    if (nvs_get_str(h, "name", user_name, &len) != ESP_OK) user_name[0] = '\0';
    nvs_close(h);
}

static void default_ble_name(char *out, size_t len) { snprintf(out, len, "NodusLux-%02X%02X", mac[4], mac[5]); }

// 1 to 24 bytes without control characters; an empty name restores the default.
static void cmd_name(nodus_link_t link, long id, const char *request) {
    char name[26];
    if (!json_str(request, "name", name, sizeof name)) {
        char esc[24 * 6 + 1], extra[200];
        json_escape(esc, sizeof esc, (const uint8_t *)(user_name[0] ? user_name : "NodusLux"), 24);
        snprintf(extra, sizeof extra, ",\"name\":\"%s\"", esc);
        reply_ok(link, id, extra);
        return;
    }
    size_t len = strlen(name);
    bool valid = len <= 24;
    for (size_t i = 0; i < len; i++) valid &= (uint8_t)name[i] >= 0x20 && name[i] != 0x7f;
    nvs_handle_t h;
    if (!valid) {
        reply_error(link, id, "bad_args");
        return;
    }
    if (nvs_open("nodus", NVS_READWRITE, &h) != ESP_OK) {
        reply_error(link, id, "failed");
        return;
    }
    esp_err_t err = len ? nvs_set_str(h, "name", name) : nvs_erase_key(h, "name");
    if (err == ESP_ERR_NVS_NOT_FOUND) err = ESP_OK;
    if (err == ESP_OK) err = nvs_commit(h);
    nvs_close(h);
    if (err != ESP_OK) {
        reply_error(link, id, "failed");
        return;
    }
    strlcpy(user_name, name, sizeof user_name);
    char ble[32];
    if (len) strlcpy(ble, name, sizeof ble);
    else default_ble_name(ble, sizeof ble);
    ble_link_set_name(ble);
    cmd_name(link, id, "{}");  // answers with the stored name
}

bool nodus_stop_requested(void) { return stop_flag; }

void nodus_send(nodus_link_t link, const char *json) {
    xSemaphoreTake(send_lock, portMAX_DELAY);
    size_t len = strlen(json);
    if (link == LINK_UART) {
        uart_link_write(json, len);
        uart_link_write("\n", 1);
    } else {
        // One write per line, so a notification never mixes two lines.
        char line[NODUS_LINE_MAX + 1];
        if (len > NODUS_LINE_MAX - 1) len = NODUS_LINE_MAX - 1;
        memcpy(line, json, len);
        line[len] = '\n';
        ble_link_write(line, len + 1);
    }
    xSemaphoreGive(send_lock);
}

// Runs on the link tasks: queues the request for the worker, or answers at once.
void nodus_on_line(nodus_link_t link, const char *line) {
    if (line[0] != '{') return;
    long id = json_int(line, "id", -1);
    if (id < 0) return;  // nothing to answer to
    char cmd[16] = "";
    json_str(line, "cmd", cmd, sizeof cmd);
    bool busy = worker_busy || uxQueueMessagesWaiting(requests) > 0;
    if (strcmp(cmd, "stop") == 0) {
        stop_flag = true;
        if (busy) {
            reply_ok(link, id, NULL);  // the worker ends its command and the access point
            return;
        }
    } else if (busy) {
        reply_error(link, id, "busy");
        return;
    }
    // Static to keep 1 KB off the link task stacks; the lock covers UART and BLE arriving at once.
    static request_t req;
    xSemaphoreTake(send_lock, portMAX_DELAY);
    req.link = link;
    strlcpy(req.line, line, sizeof req.line);
    bool queued = xQueueSend(requests, &req, 0) == pdTRUE;
    xSemaphoreGive(send_lock);
    if (!queued) reply_error(link, id, "busy");
}

static void cmd_hello(nodus_link_t link, long id) {
    char extra[640], esc[24 * 6 + 1];
    json_escape(esc, sizeof esc, (const uint8_t *)(user_name[0] ? user_name : "NodusLux"), 24);
    snprintf(extra, sizeof extra,
             ",\"name\":\"%s\",\"board\":\"esp32\",\"fw\":\"%s\",\"proto\":%d,"
             "\"mac\":\"%02x:%02x:%02x:%02x:%02x:%02x\",\"caps\":[\"scan\",\"survey\",\"ap\",\"join\",\"dhcp\",\"iperf\",\"wol\",\"pcap\",\"beacon\",\"ota\",\"name\",\"wlog\",\"blescan\",\"ping\",\"roam\"]",
             esc, esp_app_get_description()->version, NODUS_PROTO, mac[0], mac[1], mac[2], mac[3], mac[4], mac[5]);
    if (link == LINK_UART) {
        size_t n = strlen(extra);
        snprintf(extra + n, sizeof extra - n, ",\"pin\":\"%06lu\"", (unsigned long)ble_link_pin());
    }
    reply_ok(link, id, extra);
}

static void worker(void *arg) {
    static request_t r;
    for (;;) {
        xQueueReceive(requests, &r, portMAX_DELAY);
        worker_busy = true;
        long id = json_int(r.line, "id", -1);
        char cmd[16] = "";
        json_str(r.line, "cmd", cmd, sizeof cmd);
        if (strcmp(cmd, "hello") == 0) cmd_hello(r.link, id);
        else if (strcmp(cmd, "scan") == 0) cmd_scan(r.link, id);
        else if (strcmp(cmd, "survey") == 0) cmd_survey(r.link, id, r.line);
        else if (strcmp(cmd, "ap_start") == 0) cmd_ap_start(r.link, id, r.line);
        else if (strcmp(cmd, "ap_clients") == 0) cmd_ap_clients(r.link, id);
        else if (strcmp(cmd, "join") == 0) cmd_join(r.link, id, r.line);
        else if (strcmp(cmd, "leave") == 0) cmd_leave(r.link, id);
        else if (strcmp(cmd, "net") == 0) cmd_net_status(r.link, id);
        else if (strcmp(cmd, "dhcp") == 0) cmd_dhcp(r.link, id, r.line);
        else if (strcmp(cmd, "iperf") == 0) cmd_iperf(r.link, id, r.line);
        else if (strcmp(cmd, "wol") == 0) cmd_wol(r.link, id, r.line);
        else if (strcmp(cmd, "wlog") == 0) cmd_wlog(r.link, id, r.line);
        else if (strcmp(cmd, "blescan") == 0) cmd_blescan(r.link, id, r.line);
        else if (strcmp(cmd, "ping") == 0) cmd_ping(r.link, id, r.line);
        else if (strcmp(cmd, "roam") == 0) cmd_roam(r.link, id, r.line);
        else if (strcmp(cmd, "name") == 0) cmd_name(r.link, id, r.line);
        else if (strcmp(cmd, "pcap") == 0) cmd_pcap(r.link, id, r.line);
        else if (strcmp(cmd, "beacon") == 0) cmd_beacon(r.link, id, r.line);
        else if (strcmp(cmd, "ota_begin") == 0) cmd_ota_begin(r.link, id, r.line);
        else if (strcmp(cmd, "ota_data") == 0) cmd_ota_data(r.link, id, r.line);
        else if (strcmp(cmd, "ota_end") == 0) cmd_ota_end(r.link, id);
        else if (strcmp(cmd, "ota_abort") == 0) cmd_ota_abort(r.link, id);
        else if (strcmp(cmd, "ap_stop") == 0) {
            ap_stop();
            reply_ok(r.link, id, NULL);
        } else if (strcmp(cmd, "stop") == 0) reply_ok(r.link, id, NULL);
        else reply_error(r.link, id, "unknown_cmd");
        if (stop_flag) {
            ap_stop();
            stop_flag = false;
        }
        worker_busy = false;
    }
}

void app_main(void) {
    esp_err_t err = nvs_flash_init();
    if (err == ESP_ERR_NVS_NO_FREE_PAGES || err == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        ESP_ERROR_CHECK(nvs_flash_erase());
        ESP_ERROR_CHECK(nvs_flash_init());
    }
    esp_read_mac(mac, ESP_MAC_WIFI_STA);
    requests = xQueueCreate(1, sizeof(request_t));
    send_lock = xSemaphoreCreateMutex();

    wifi_init();
    net_init();
    load_name();
    char name[32];
    if (user_name[0]) strlcpy(name, user_name, sizeof name);
    else default_ble_name(name, sizeof name);
    ble_link_start(name);
    uart_link_start();
    // Wi-Fi and BLE drivers log at info level during start; after that only errors.
    esp_log_level_set("*", ESP_LOG_ERROR);
    xTaskCreate(worker, "nodus_worker", 8192, NULL, 5, NULL);
}
