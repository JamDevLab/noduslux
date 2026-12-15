// Wi-Fi commands: scan, channel survey (promiscuous mode) and the test access point.
#include <stdio.h>
#include <string.h>

#include "esp_event.h"
#include "esp_netif.h"
#include "esp_timer.h"
#include "esp_wifi.h"
#include "esp_wifi_ap_get_sta_list.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/task.h"
#include "mbedtls/base64.h"
#include "nodus.h"

static esp_timer_handle_t ap_timer;
static bool ap_on;

static void ap_timeout(void *arg) { ap_stop(); }

void wifi_init(void) {
    ESP_ERROR_CHECK(esp_netif_init());
    ESP_ERROR_CHECK(esp_event_loop_create_default());
    esp_netif_create_default_wifi_sta();
    esp_netif_create_default_wifi_ap();
    wifi_init_config_t cfg = WIFI_INIT_CONFIG_DEFAULT();
    ESP_ERROR_CHECK(esp_wifi_init(&cfg));
    ESP_ERROR_CHECK(esp_wifi_set_storage(WIFI_STORAGE_RAM));  // never store the test AP password
    ESP_ERROR_CHECK(esp_wifi_set_mode(WIFI_MODE_STA));
    ESP_ERROR_CHECK(esp_wifi_start());
    const esp_timer_create_args_t args = {.callback = ap_timeout, .name = "ap_off"};
    ESP_ERROR_CHECK(esp_timer_create(&args, &ap_timer));
}

static const char *auth_name(wifi_auth_mode_t mode) {
    switch (mode) {
        case WIFI_AUTH_OPEN: return "open";
        case WIFI_AUTH_WEP: return "wep";
        case WIFI_AUTH_WPA_PSK: return "wpa";
        case WIFI_AUTH_WPA2_PSK:
        case WIFI_AUTH_WPA_WPA2_PSK: return "wpa2";
        case WIFI_AUTH_WPA3_PSK: return "wpa3";
        case WIFI_AUTH_WPA2_WPA3_PSK: return "wpa2_wpa3";
        case WIFI_AUTH_OWE: return "owe";
        case WIFI_AUTH_WPA2_ENTERPRISE: return "ent";
        default: return "other";
    }
}

void cmd_scan(nodus_link_t link, long id) {
    if (esp_wifi_scan_start(NULL, true) != ESP_OK) {
        reply_error(link, id, "failed");
        return;
    }
    static wifi_ap_record_t recs[30];
    uint16_t n = sizeof recs / sizeof recs[0];
    esp_wifi_scan_get_ap_records(&n, recs);
    for (uint16_t i = 0; i < n && !nodus_stop_requested(); i++) {
        char ssid[33 * 6 + 1];
        json_escape(ssid, sizeof ssid, recs[i].ssid, sizeof recs[i].ssid);
        char line[384];
        const uint8_t *b = recs[i].bssid;
        snprintf(line, sizeof line,
                 "{\"ev\":\"net\",\"ssid\":\"%s\",\"bssid\":\"%02x:%02x:%02x:%02x:%02x:%02x\",\"ch\":%d,\"rssi\":%d,\"auth\":\"%s\"}",
                 ssid, b[0], b[1], b[2], b[3], b[4], b[5], recs[i].primary, recs[i].rssi, auth_name(recs[i].authmode));
        nodus_send(link, line);
    }
    char extra[24];
    snprintf(extra, sizeof extra, ",\"count\":%u", n);
    reply_ok(link, id, extra);
}

// ---- survey ----

static volatile uint32_t frames, deauths;
static volatile uint64_t air_us;

// Data rate of a received frame in kbit/s (rx_ctrl of the classic ESP32).
static uint32_t rate_kbps(const wifi_pkt_rx_ctrl_t *rx) {
    if (rx->sig_mode == 0) {
        switch (rx->rate) {  // non-HT PHY rate codes
            case 0: return 1000;
            case 1: case 5: return 2000;
            case 2: case 6: return 5500;
            case 3: case 7: return 11000;
            case 0xB: return 6000;
            case 0xF: return 9000;
            case 0xA: return 12000;
            case 0xE: return 18000;
            case 0x9: return 24000;
            case 0xD: return 36000;
            case 0x8: return 48000;
            case 0xC: return 54000;
            default: return 1000;
        }
    }
    static const uint16_t ht20[8] = {6500, 13000, 19500, 26000, 39000, 52000, 58500, 65000};
    uint32_t r = ht20[rx->mcs % 8] * (rx->mcs / 8 + 1);
    return rx->cwb ? r * 2 : r;
}

static void sniff(void *buf, wifi_promiscuous_pkt_type_t type) {
    const wifi_promiscuous_pkt_t *pkt = buf;
    const wifi_pkt_rx_ctrl_t *rx = &pkt->rx_ctrl;
    frames++;
    uint32_t kbps = rate_kbps(rx);
    uint32_t preamble = rx->sig_mode ? 36 : (kbps <= 11000 ? 192 : 20);
    air_us += preamble + (uint64_t)rx->sig_len * 8 * 1000 / kbps;
    if (type == WIFI_PKT_MGMT && rx->sig_len >= 1) {
        uint8_t subtype = pkt->payload[0] >> 4;
        if (subtype == 0xC || subtype == 0xA) deauths++;  // deauthentication, disassociation
    }
}

void cmd_survey(nodus_link_t link, long id, const char *request) {
    if (ap_on) {
        reply_error(link, id, "busy");
        return;
    }
    int channels[14];
    int count = json_int_array(request, "channels", channels, 14);
    if (count == 0) {
        for (int c = 1; c <= 13; c++) channels[count++] = c;
    }
    long dwell = json_int(request, "dwell", 200);
    if (dwell < 50 || dwell > 1000) {
        reply_error(link, id, "bad_args");
        return;
    }
    const wifi_promiscuous_filter_t filter = {.filter_mask = WIFI_PROMIS_FILTER_MASK_ALL};
    esp_wifi_set_promiscuous_filter(&filter);
    esp_wifi_set_promiscuous_rx_cb(sniff);
    esp_wifi_set_promiscuous(true);
    for (int i = 0; i < count && !nodus_stop_requested(); i++) {
        if (channels[i] < 1 || channels[i] > 13) continue;
        esp_wifi_set_channel(channels[i], WIFI_SECOND_CHAN_NONE);
        frames = 0;
        deauths = 0;
        air_us = 0;
        vTaskDelay(pdMS_TO_TICKS(dwell));
        uint64_t busy = air_us * 100 / ((uint64_t)dwell * 1000);
        char line[128];
        snprintf(line, sizeof line, "{\"ev\":\"survey\",\"ch\":%d,\"frames\":%lu,\"busy\":%u,\"deauth\":%lu}", channels[i],
                 (unsigned long)frames, (unsigned)(busy > 100 ? 100 : busy), (unsigned long)deauths);
        nodus_send(link, line);
    }
    esp_wifi_set_promiscuous(false);
    reply_ok(link, id, NULL);
}

// ---- test access point ----

bool ap_running(void) { return ap_on; }

void ap_stop(void) {
    esp_timer_stop(ap_timer);
    if (!ap_on) return;
    esp_wifi_set_mode(WIFI_MODE_STA);
    ap_on = false;
}

void cmd_ap_start(nodus_link_t link, long id, const char *request) {
    wifi_config_t cfg = {0};
    char ssid[33] = "", pass[65] = "";
    json_str(request, "ssid", ssid, sizeof ssid);
    bool has_pass = json_str(request, "pass", pass, sizeof pass) && pass[0];
    long ch = json_int(request, "ch", 6);
    long minutes = json_int(request, "minutes", 10);
    size_t plen = strlen(pass);
    if (!ssid[0] || ch < 1 || ch > 13 || minutes < 1 || minutes > 60 || (has_pass && (plen < 8 || plen > 63))) {
        reply_error(link, id, "bad_args");
        return;
    }
    memcpy(cfg.ap.ssid, ssid, strlen(ssid));
    cfg.ap.ssid_len = strlen(ssid);
    cfg.ap.channel = ch;
    cfg.ap.max_connection = 4;
    cfg.ap.authmode = has_pass ? WIFI_AUTH_WPA2_PSK : WIFI_AUTH_OPEN;
    if (has_pass) memcpy(cfg.ap.password, pass, plen);
    esp_timer_stop(ap_timer);
    if (esp_wifi_set_mode(WIFI_MODE_APSTA) != ESP_OK || esp_wifi_set_config(WIFI_IF_AP, &cfg) != ESP_OK) {
        esp_wifi_set_mode(WIFI_MODE_STA);
        reply_error(link, id, "failed");
        return;
    }
    ap_on = true;
    esp_timer_start_once(ap_timer, (uint64_t)minutes * 60 * 1000000);
    reply_ok(link, id, NULL);
}

void cmd_ap_clients(nodus_link_t link, long id) {
    wifi_sta_list_t stas = {0};
    wifi_sta_mac_ip_list_t ips = {0};
    if (ap_on) {
        esp_wifi_ap_get_sta_list(&stas);
        esp_wifi_ap_get_sta_list_with_ip(&stas, &ips);
    }
    char extra[NODUS_LINE_MAX - 32];
    size_t n = (size_t)snprintf(extra, sizeof extra, ",\"clients\":[");
    for (int i = 0; i < stas.num && n < sizeof extra - 96; i++) {
        const uint8_t *m = stas.sta[i].mac;
        char ip[16] = "";
        for (int j = 0; j < ips.num; j++) {
            if (memcmp(ips.sta[j].mac, m, 6) == 0 && ips.sta[j].ip.addr) snprintf(ip, sizeof ip, IPSTR, IP2STR(&ips.sta[j].ip));
        }
        n += (size_t)snprintf(extra + n, sizeof extra - n, "%s{\"mac\":\"%02x:%02x:%02x:%02x:%02x:%02x\",\"ip\":\"%s\",\"rssi\":%d}",
                              i ? "," : "", m[0], m[1], m[2], m[3], m[4], m[5], ip, stas.sta[i].rssi);
    }
    snprintf(extra + n, sizeof extra - n, "]");
    reply_ok(link, id, extra);
}

// ---- packet capture: frames go to the app as events, the app writes the pcap file ----

#define SNAP 256
typedef struct {
    uint32_t t_us;
    uint16_t len, cap;
    int8_t rssi;
    uint8_t ch, rate;  // primary channel, data rate in 500 kbit/s (radiotap unit)
    uint8_t d[SNAP];
} captured_t;

static QueueHandle_t captured;
static volatile uint32_t dropped;
static uint8_t capture_types;  // bit per wifi_promiscuous_pkt_type_t

static void capture(void *buf, wifi_promiscuous_pkt_type_t type) {
    if (!(capture_types & (1 << type))) return;
    const wifi_promiscuous_pkt_t *pkt = buf;
    int len = pkt->rx_ctrl.sig_len - 4;  // without the FCS
    if (len <= 0) return;
    static captured_t c;  // only the Wi-Fi task calls this
    c.t_us = (uint32_t)esp_timer_get_time();
    c.len = (uint16_t)len;
    c.cap = (uint16_t)(len > SNAP ? SNAP : len);
    c.rssi = (int8_t)pkt->rx_ctrl.rssi;
    c.ch = (uint8_t)pkt->rx_ctrl.channel;
    uint32_t r = rate_kbps(&pkt->rx_ctrl) / 500;
    c.rate = (uint8_t)(r > 255 ? 255 : r);
    memcpy(c.d, pkt->payload, c.cap);
    if (xQueueSend(captured, &c, 0) != pdTRUE) dropped++;  // the link is slower than the air: drop, do not block Wi-Fi
}

void cmd_pcap(nodus_link_t link, long id, const char *request) {
    if (ap_on) {
        reply_error(link, id, "busy");
        return;
    }
    long ch = json_int(request, "ch", 6);
    long seconds = json_int(request, "seconds", 30);
    long max = json_int(request, "max", 2000);
    char filter[8] = "mgmt";
    json_str(request, "filter", filter, sizeof filter);
    if (ch < 1 || ch > 13 || seconds < 1 || seconds > 300 || max < 1 || max > 20000) {
        reply_error(link, id, "bad_args");
        return;
    }
    capture_types = strcmp(filter, "all") == 0    ? 0xFF
                    : strcmp(filter, "data") == 0 ? (1 << WIFI_PKT_DATA)
                                                  : (1 << WIFI_PKT_MGMT);
    if (!captured) captured = xQueueCreate(12, sizeof(captured_t));
    xQueueReset(captured);
    dropped = 0;
    const wifi_promiscuous_filter_t f = {.filter_mask = WIFI_PROMIS_FILTER_MASK_MGMT | WIFI_PROMIS_FILTER_MASK_DATA | WIFI_PROMIS_FILTER_MASK_CTRL};
    esp_wifi_set_promiscuous_filter(&f);
    esp_wifi_set_promiscuous_rx_cb(capture);
    esp_wifi_set_promiscuous(true);
    esp_wifi_set_channel(ch, WIFI_SECOND_CHAN_NONE);
    static captured_t c;
    static char line[NODUS_LINE_MAX];
    static unsigned char b64[SNAP * 4 / 3 + 8];
    long count = 0;
    int64_t end = esp_timer_get_time() + seconds * 1000000LL;
    while (count < max && esp_timer_get_time() < end && !nodus_stop_requested()) {
        if (xQueueReceive(captured, &c, pdMS_TO_TICKS(100)) != pdTRUE) continue;
        size_t n = 0;
        mbedtls_base64_encode(b64, sizeof b64, &n, c.d, c.cap);
        snprintf(line, sizeof line, "{\"ev\":\"pkt\",\"t\":%lu,\"len\":%u,\"rssi\":%d,\"ch\":%u,\"rate\":%u,\"d\":\"%s\"}", (unsigned long)c.t_us, c.len,
                 c.rssi, c.ch, c.rate, b64);
        nodus_send(link, line);
        count++;
    }
    esp_wifi_set_promiscuous(false);
    char extra[48];
    snprintf(extra, sizeof extra, ",\"count\":%ld,\"dropped\":%lu", count, (unsigned long)dropped);
    reply_ok(link, id, extra);
}

// ---- test SSIDs: beacon frames only, nobody can connect; at most 4 names and 10 minutes ----

static int beacon_frame(uint8_t *f, const char *ssid, const uint8_t *bssid, uint8_t ch, uint16_t seq) {
    static const uint8_t head[] = {0x80, 0x00, 0x00, 0x00, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff};
    int n = 0;
    memcpy(f, head, sizeof head);
    n = sizeof head;
    memcpy(f + n, bssid, 6);  // source
    memcpy(f + n + 6, bssid, 6);  // BSSID
    n += 12;
    f[n++] = (uint8_t)(seq << 4);
    f[n++] = (uint8_t)(seq >> 4);
    memset(f + n, 0, 8);  // timestamp, filled by the driver
    n += 8;
    f[n++] = 0x64;  // beacon interval 100 TU
    f[n++] = 0x00;
    f[n++] = 0x01;  // capability: ESS, open
    f[n++] = 0x00;
    size_t l = strlen(ssid);
    f[n++] = 0;
    f[n++] = (uint8_t)l;
    memcpy(f + n, ssid, l);
    n += (int)l;
    const uint8_t rates[] = {1, 8, 0x82, 0x84, 0x8b, 0x96, 0x24, 0x30, 0x48, 0x6c};
    memcpy(f + n, rates, sizeof rates);
    n += sizeof rates;
    f[n++] = 3;  // DS parameter set: channel
    f[n++] = 1;
    f[n++] = ch;
    return n;
}

void cmd_beacon(nodus_link_t link, long id, const char *request) {
    char base[25] = "";
    static char names[4][33];
    int named = json_str_array(request, "ssids", names, 4);  // exact names; since 0.2.1
    long count = named > 0 ? named : json_int(request, "count", 1);
    if (named == 0) json_str(request, "ssid", base, sizeof base);
    long ch = json_int(request, "ch", 6);
    long minutes = json_int(request, "minutes", 2);
    if (named < 0 || (named == 0 && !base[0]) || count < 1 || count > 4 || ch < 1 || ch > 13 || minutes < 1 || minutes > 10 || ap_on || net_joined()) {
        reply_error(link, id, ap_on || net_joined() ? "busy" : "bad_args");
        return;
    }
    esp_wifi_set_promiscuous(true);  // lets us pick the channel while not connected
    esp_wifi_set_channel(ch, WIFI_SECOND_CHAN_NONE);
    uint8_t own[6];
    esp_wifi_get_mac(WIFI_IF_STA, own);
    static uint8_t frame[128];
    uint16_t seq = 0;
    int64_t end = esp_timer_get_time() + minutes * 60000000LL;
    while (esp_timer_get_time() < end && !nodus_stop_requested()) {
        for (int i = 0; i < count; i++) {
            char ssid[33];
            if (named > 0) snprintf(ssid, sizeof ssid, "%s", names[i]);
            else if (count == 1) snprintf(ssid, sizeof ssid, "%s", base);
            else snprintf(ssid, sizeof ssid, "%.24s-%d", base, (i + 1) & 7);
            uint8_t bssid[6];
            memcpy(bssid, own, 6);
            bssid[0] |= 0x02;  // locally administered, one per name
            bssid[5] ^= (uint8_t)(i + 1);
            int n = beacon_frame(frame, ssid, bssid, (uint8_t)ch, seq++);
            esp_wifi_80211_tx(WIFI_IF_STA, frame, n, false);
        }
        vTaskDelay(pdMS_TO_TICKS(100));
    }
    esp_wifi_set_promiscuous(false);
    reply_ok(link, id, NULL);
}
