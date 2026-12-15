// Commands that need the module inside a network: join, DHCP server search, iperf sink, Wake-on-LAN relay.
#include <errno.h>
#include <stdio.h>
#include <string.h>

#include "esp_event.h"
#include "esp_netif.h"
#include "esp_random.h"
#include "esp_timer.h"
#include "esp_wifi.h"
#include "freertos/FreeRTOS.h"
#include "freertos/event_groups.h"
#include "lwip/netdb.h"
#include "lwip/sockets.h"
#include "nodus.h"

#define GOT_IP BIT0
#define FAILED BIT1

static EventGroupHandle_t events;
static esp_netif_t *sta;
static volatile bool joined, joining;
static volatile int last_reason;

static void on_event(void *arg, esp_event_base_t base, int32_t id, void *data) {
    if (base == WIFI_EVENT && id == WIFI_EVENT_STA_DISCONNECTED) {
        joined = false;
        last_reason = ((wifi_event_sta_disconnected_t *)data)->reason;
        if (joining) xEventGroupSetBits(events, FAILED);
    } else if (base == IP_EVENT && id == IP_EVENT_STA_GOT_IP) {
        joined = true;
        xEventGroupSetBits(events, GOT_IP);
    }
}

void net_init(void) {
    events = xEventGroupCreate();
    sta = esp_netif_get_handle_from_ifkey("WIFI_STA_DEF");
    esp_event_handler_register(WIFI_EVENT, WIFI_EVENT_STA_DISCONNECTED, on_event, NULL);
    esp_event_handler_register(IP_EVENT, IP_EVENT_STA_GOT_IP, on_event, NULL);
}

bool net_joined(void) { return joined; }

static void net_info(char *out, size_t len) {
    esp_netif_ip_info_t ip = {0};
    esp_netif_dns_info_t dns = {0};
    wifi_ap_record_t ap = {0};
    esp_netif_get_ip_info(sta, &ip);
    esp_netif_get_dns_info(sta, ESP_NETIF_DNS_MAIN, &dns);
    esp_wifi_sta_get_ap_info(&ap);
    char ssid[33 * 6 + 1];
    json_escape(ssid, sizeof ssid, ap.ssid, sizeof ap.ssid);
    snprintf(out, len,
             ",\"ssid\":\"%s\",\"ip\":\"" IPSTR "\",\"mask\":\"" IPSTR "\",\"gw\":\"" IPSTR "\",\"dns\":\"" IPSTR
             "\",\"bssid\":\"%02x:%02x:%02x:%02x:%02x:%02x\",\"ch\":%d,\"rssi\":%d",
             ssid, IP2STR(&ip.ip), IP2STR(&ip.netmask), IP2STR(&ip.gw), IP2STR(&dns.ip.u_addr.ip4), ap.bssid[0], ap.bssid[1],
             ap.bssid[2], ap.bssid[3], ap.bssid[4], ap.bssid[5], ap.primary, ap.rssi);
}

void cmd_join(nodus_link_t link, long id, const char *request) {
    wifi_config_t cfg = {0};
    char ssid[33] = "", pass[65] = "";
    if (!json_str(request, "ssid", ssid, sizeof ssid) || !ssid[0]) {
        reply_error(link, id, "bad_args");
        return;
    }
    json_str(request, "pass", pass, sizeof pass);
    memcpy(cfg.sta.ssid, ssid, strlen(ssid));
    memcpy(cfg.sta.password, pass, strlen(pass));
    esp_wifi_disconnect();
    xEventGroupClearBits(events, GOT_IP | FAILED);
    joining = true;
    if (esp_wifi_set_config(WIFI_IF_STA, &cfg) != ESP_OK || esp_wifi_connect() != ESP_OK) {
        joining = false;
        reply_error(link, id, "failed");
        return;
    }
    EventBits_t bits = xEventGroupWaitBits(events, GOT_IP | FAILED, pdFALSE, pdFALSE, pdMS_TO_TICKS(20000));
    joining = false;
    if (!(bits & GOT_IP)) {
        esp_wifi_disconnect();
        int r = last_reason;
        reply_error(link, id, (bits & FAILED) == 0 ? "timeout"
                              : r == WIFI_REASON_NO_AP_FOUND ? "not_found"
                              : (r == WIFI_REASON_AUTH_FAIL || r == WIFI_REASON_4WAY_HANDSHAKE_TIMEOUT || r == WIFI_REASON_HANDSHAKE_TIMEOUT)
                                  ? "auth_failed"
                                  : "failed");
        return;
    }
    char extra[320];
    net_info(extra, sizeof extra);
    reply_ok(link, id, extra);
}

void cmd_leave(nodus_link_t link, long id) {
    joined = false;
    esp_wifi_disconnect();
    wifi_config_t cfg = {0};
    esp_wifi_set_config(WIFI_IF_STA, &cfg);  // forget the password
    reply_ok(link, id, NULL);
}

void cmd_net_status(nodus_link_t link, long id) {
    char extra[340] = ",\"joined\":false";
    if (joined) {
        strcpy(extra, ",\"joined\":true");
        net_info(extra + strlen(extra), sizeof extra - strlen(extra));
    }
    reply_ok(link, id, extra);
}

static bool need_net(nodus_link_t link, long id) {
    if (joined) return true;
    reply_error(link, id, "not_joined");
    return false;
}

// ---- DHCP server search ----

static int dhcp_discover(uint8_t *p, uint32_t xid, const uint8_t *chaddr) {
    memset(p, 0, 300);
    p[0] = 1;  // BOOTREQUEST
    p[1] = 1;
    p[2] = 6;
    memcpy(p + 4, &xid, 4);
    p[10] = 0x80;  // broadcast flag: servers answer to 255.255.255.255
    memcpy(p + 28, chaddr, 6);
    const uint8_t opts[] = {0x63, 0x82, 0x53, 0x63, 53, 1, 1, 55, 6, 1, 3, 6, 15, 51, 54, 255};
    memcpy(p + 236, opts, sizeof opts);
    return 300;
}

static void ip_text(char *out, const uint8_t *p) { sprintf(out, "%u.%u.%u.%u", p[0], p[1], p[2], p[3]); }

void cmd_dhcp(nodus_link_t link, long id, const char *request) {
    if (!need_net(link, id)) return;
    long wait = json_int(request, "wait", 3000);
    if (wait < 500 || wait > 10000) {
        reply_error(link, id, "bad_args");
        return;
    }
    // Port 68 belongs to our own DHCP client: stop it and keep the address statically during the search.
    esp_netif_ip_info_t own;
    esp_netif_get_ip_info(sta, &own);
    esp_netif_dhcpc_stop(sta);
    esp_netif_set_ip_info(sta, &own);

    int s = socket(AF_INET, SOCK_DGRAM, 0);
    int on = 1;
    setsockopt(s, SOL_SOCKET, SO_BROADCAST, &on, sizeof on);
    setsockopt(s, SOL_SOCKET, SO_REUSEADDR, &on, sizeof on);
    struct sockaddr_in me = {.sin_family = AF_INET, .sin_port = htons(68), .sin_addr.s_addr = htonl(INADDR_ANY)};
    int count = 0;
    if (s < 0 || bind(s, (struct sockaddr *)&me, sizeof me) < 0) {
        if (s >= 0) close(s);
        esp_netif_dhcpc_start(sta);
        reply_error(link, id, "failed");
        return;
    }
    struct timeval tv = {.tv_sec = 0, .tv_usec = 200000};
    setsockopt(s, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof tv);
    // A random, locally administered client address: the offers never touch a real lease, and we never request one.
    uint8_t chaddr[6];
    esp_fill_random(chaddr, 6);
    chaddr[0] = (chaddr[0] & 0xFC) | 0x02;
    uint32_t xid = esp_random();
    static uint8_t pkt[548];
    int len = dhcp_discover(pkt, xid, chaddr);
    struct sockaddr_in all = {.sin_family = AF_INET, .sin_port = htons(67), .sin_addr.s_addr = htonl(INADDR_BROADCAST)};
    sendto(s, pkt, len, 0, (struct sockaddr *)&all, sizeof all);

    uint8_t seen[8][4];
    int64_t end = esp_timer_get_time() + wait * 1000LL;
    while (esp_timer_get_time() < end && !nodus_stop_requested()) {
        struct sockaddr_in from;
        socklen_t flen = sizeof from;
        int n = recvfrom(s, pkt, sizeof pkt, 0, (struct sockaddr *)&from, &flen);
        if (n < 240 || pkt[0] != 2 || memcmp(pkt + 4, &xid, 4) != 0) continue;
        uint8_t type = 0, server[4] = {0}, mask[4] = {0}, router[4] = {0}, dns[4] = {0};
        uint32_t lease = 0;
        memcpy(server, &from.sin_addr.s_addr, 4);
        for (int i = 240; i + 1 < n && pkt[i] != 255;) {
            uint8_t o = pkt[i];
            if (o == 0) { i++; continue; }
            uint8_t l = pkt[i + 1];
            const uint8_t *v = pkt + i + 2;
            if (i + 2 + l > n) break;
            if (o == 53 && l >= 1) type = v[0];
            if (o == 54 && l >= 4) memcpy(server, v, 4);
            if (o == 1 && l >= 4) memcpy(mask, v, 4);
            if (o == 3 && l >= 4) memcpy(router, v, 4);
            if (o == 6 && l >= 4) memcpy(dns, v, 4);
            if (o == 51 && l >= 4) lease = (uint32_t)v[0] << 24 | v[1] << 16 | v[2] << 8 | v[3];
            i += 2 + l;
        }
        if (type != 2) continue;  // only offers
        bool dup = false;
        for (int k = 0; k < count && k < 8; k++) dup |= memcmp(seen[k], server, 4) == 0;
        if (dup) continue;
        if (count < 8) memcpy(seen[count], server, 4);
        count++;
        char a[16], b[16], c[16], d[16], e[16];
        ip_text(a, server);
        ip_text(b, pkt + 16);  // yiaddr: the offered address
        ip_text(c, mask);
        ip_text(d, router);
        ip_text(e, dns);
        char line[256];
        snprintf(line, sizeof line,
                 "{\"ev\":\"dhcp\",\"server\":\"%s\",\"offer\":\"%s\",\"mask\":\"%s\",\"router\":\"%s\",\"dns\":\"%s\",\"lease\":%lu}",
                 a, b, c, d, e, (unsigned long)lease);
        nodus_send(link, line);
    }
    close(s);
    esp_netif_dhcpc_start(sta);
    char extra[24];
    snprintf(extra, sizeof extra, ",\"count\":%d", count);
    reply_ok(link, id, extra);
}

// ---- iperf sink: accepts one TCP client (iperf2 or the app's "TCP sink" mode) and counts what arrives ----

void cmd_iperf(nodus_link_t link, long id, const char *request) {
    if (!joined && !ap_running()) {
        reply_error(link, id, "not_joined");
        return;
    }
    long port = json_int(request, "port", 5001);
    long wait = json_int(request, "wait", 60);  // seconds to wait for a client
    if (port < 1 || port > 65535 || wait < 5 || wait > 300) {
        reply_error(link, id, "bad_args");
        return;
    }
    int ls = socket(AF_INET, SOCK_STREAM, 0);
    int on = 1;
    setsockopt(ls, SOL_SOCKET, SO_REUSEADDR, &on, sizeof on);
    struct sockaddr_in me = {.sin_family = AF_INET, .sin_port = htons(port), .sin_addr.s_addr = htonl(INADDR_ANY)};
    if (ls < 0 || bind(ls, (struct sockaddr *)&me, sizeof me) < 0 || listen(ls, 1) < 0) {
        if (ls >= 0) close(ls);
        reply_error(link, id, "failed");
        return;
    }
    esp_netif_ip_info_t ip = {0};
    esp_netif_get_ip_info(joined ? sta : esp_netif_get_handle_from_ifkey("WIFI_AP_DEF"), &ip);
    char line[96];
    snprintf(line, sizeof line, "{\"ev\":\"listen\",\"ip\":\"" IPSTR "\",\"port\":%ld}", IP2STR(&ip.ip), port);
    nodus_send(link, line);

    struct timeval tv = {.tv_sec = 0, .tv_usec = 250000};
    setsockopt(ls, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof tv);  // makes accept() return, to watch stop and the deadline
    int64_t end = esp_timer_get_time() + wait * 1000000LL;
    int c = -1;
    while (c < 0 && esp_timer_get_time() < end && !nodus_stop_requested()) c = accept(ls, NULL, NULL);
    close(ls);
    if (c < 0) {
        reply_error(link, id, nodus_stop_requested() ? "stopped" : "timeout");
        return;
    }
    setsockopt(c, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof tv);
    static uint8_t buf[4096];
    uint64_t total = 0, second = 0;
    int64_t start = esp_timer_get_time(), tick = start + 1000000;
    int sec = 0;
    for (;;) {
        int n = recv(c, buf, sizeof buf, 0);
        if (n == 0 || (n < 0 && errno != EAGAIN && errno != EWOULDBLOCK)) break;  // client finished
        if (n > 0) {
            total += n;
            second += n;
        }
        int64_t now = esp_timer_get_time();
        if (now >= tick) {
            snprintf(line, sizeof line, "{\"ev\":\"iperf\",\"sec\":%d,\"kbps\":%llu}", ++sec, (unsigned long long)(second * 8 / 1000));
            nodus_send(link, line);
            second = 0;
            tick += 1000000;
        }
        if (nodus_stop_requested() || now - start > 120000000LL) break;
    }
    close(c);
    int64_t ms = (esp_timer_get_time() - start) / 1000;
    char extra[96];
    snprintf(extra, sizeof extra, ",\"bytes\":%llu,\"ms\":%lld,\"kbps\":%llu", (unsigned long long)total, (long long)ms,
             (unsigned long long)(ms > 0 ? total * 8 / ms : 0));
    reply_ok(link, id, extra);
}

// ---- Wake-on-LAN relay: the module sends the magic packet inside the network it joined ----

void cmd_wol(nodus_link_t link, long id, const char *request) {
    if (!need_net(link, id)) return;
    char text[24] = "";
    unsigned m[6];
    json_str(request, "mac", text, sizeof text);
    if (sscanf(text, "%x:%x:%x:%x:%x:%x", &m[0], &m[1], &m[2], &m[3], &m[4], &m[5]) != 6) {
        reply_error(link, id, "bad_args");
        return;
    }
    uint8_t pkt[102];
    memset(pkt, 0xFF, 6);
    for (int i = 0; i < 16; i++)
        for (int k = 0; k < 6; k++) pkt[6 + i * 6 + k] = (uint8_t)m[k];
    int s = socket(AF_INET, SOCK_DGRAM, 0);
    int on = 1;
    setsockopt(s, SOL_SOCKET, SO_BROADCAST, &on, sizeof on);
    struct sockaddr_in all = {.sin_family = AF_INET, .sin_port = htons(9), .sin_addr.s_addr = htonl(INADDR_BROADCAST)};
    int sent = s < 0 ? -1 : sendto(s, pkt, sizeof pkt, 0, (struct sockaddr *)&all, sizeof all);
    if (s >= 0) close(s);
    if (sent != sizeof pkt) reply_error(link, id, "failed");
    else reply_ok(link, id, NULL);
}

// ---- Wi-Fi quality log: RSSI, channel and the round trip to the gateway, one event per sample ----

// One ICMP echo to the gateway; round trip in microseconds, or -1 on timeout. Raw socket: the IP header comes with the reply.
static long ping_gateway(uint32_t gw, uint16_t seq, int timeout_ms) {
    int s = socket(AF_INET, SOCK_RAW, IPPROTO_ICMP);
    if (s < 0) return -1;
    struct timeval tv = {.tv_sec = timeout_ms / 1000, .tv_usec = (timeout_ms % 1000) * 1000};
    setsockopt(s, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof tv);
    uint8_t pkt[16] = {8, 0, 0, 0, 0x4e, 0x4c, seq >> 8, seq & 0xff, 'N', 'o', 'd', 'u', 's', 'L', 'u', 'x'};
    uint32_t sum = 0;
    for (int i = 0; i < 16; i += 2) sum += (uint32_t)pkt[i] << 8 | pkt[i + 1];
    sum = (sum & 0xffff) + (sum >> 16);
    sum = (sum & 0xffff) + (sum >> 16);
    pkt[2] = (~sum >> 8) & 0xff;
    pkt[3] = ~sum & 0xff;
    struct sockaddr_in to = {.sin_family = AF_INET, .sin_addr.s_addr = gw};
    int64_t start = esp_timer_get_time(), end = start + timeout_ms * 1000LL;
    long rtt = -1;
    if (sendto(s, pkt, sizeof pkt, 0, (struct sockaddr *)&to, sizeof to) == sizeof pkt) {
        uint8_t rx[64];
        while (esp_timer_get_time() < end) {
            int n = recv(s, rx, sizeof rx, 0);
            if (n < 0) break;
            int ihl = (rx[0] & 0x0f) * 4;
            if (n >= ihl + 8 && rx[ihl] == 0 && rx[ihl + 6] == (seq >> 8) && rx[ihl + 7] == (seq & 0xff)) {
                rtt = (long)(esp_timer_get_time() - start);
                break;
            }
        }
    }
    close(s);
    return rtt;
}

void cmd_wlog(nodus_link_t link, long id, const char *request) {
    long minutes = json_int(request, "minutes", 5), every = json_int(request, "every", 2);
    if (minutes < 1 || minutes > 30 || every < 1 || every > 10) {
        reply_error(link, id, "bad_args");
        return;
    }
    if (!need_net(link, id)) return;
    esp_netif_ip_info_t ip = {0};
    esp_netif_get_ip_info(sta, &ip);
    int64_t end = esp_timer_get_time() + minutes * 60000000LL, tick = esp_timer_get_time();
    long n = 0, lost = 0;
    while (esp_timer_get_time() < end && !nodus_stop_requested()) {
        wifi_ap_record_t ap = {0};
        bool up = joined && esp_wifi_sta_get_ap_info(&ap) == ESP_OK;
        long rtt = up ? ping_gateway(ip.gw.addr, (uint16_t)n, 1000) : -1;
        char line[96];
        snprintf(line, sizeof line, "{\"ev\":\"wlog\",\"n\":%ld,\"rssi\":%d,\"ch\":%d,\"rtt\":%ld}", n, up ? ap.rssi : 0, up ? ap.primary : 0,
                 rtt < 0 ? -1 : (rtt + 50) / 100);  // rtt in tenths of a millisecond
        nodus_send(link, line);
        n++;
        if (rtt < 0) lost++;
        tick += every * 1000000LL;
        while (esp_timer_get_time() < tick && !nodus_stop_requested()) vTaskDelay(pdMS_TO_TICKS(50));
    }
    char extra[48];
    snprintf(extra, sizeof extra, ",\"samples\":%ld,\"lost\":%ld", n, lost);
    reply_ok(link, id, extra);
}

// ---- remote ping: the module pings a host inside the network it joined ----

void cmd_ping(nodus_link_t link, long id, const char *request) {
    char host[64] = "";
    long count = json_int(request, "count", 4);
    if (!json_str(request, "host", host, sizeof host) || !host[0] || count < 1 || count > 20) {
        reply_error(link, id, "bad_args");
        return;
    }
    if (!need_net(link, id)) return;
    struct addrinfo hints = {.ai_family = AF_INET}, *res = NULL;
    if (getaddrinfo(host, NULL, &hints, &res) != 0 || !res) {
        reply_error(link, id, "not_found");
        return;
    }
    uint32_t addr = ((struct sockaddr_in *)res->ai_addr)->sin_addr.s_addr;
    freeaddrinfo(res);
    long lost = 0, min = -1, max = 0, sum = 0, n = 0;
    for (long i = 0; i < count && !nodus_stop_requested(); i++) {
        long us = ping_gateway(addr, (uint16_t)(0x4000 + i), 1000);
        long t = us < 0 ? -1 : (us + 50) / 100;  // tenths of a millisecond
        char line[64];
        snprintf(line, sizeof line, "{\"ev\":\"ping\",\"seq\":%ld,\"rtt\":%ld}", i, t);
        nodus_send(link, line);
        if (t < 0) lost++;
        else {
            n++;
            sum += t;
            if (min < 0 || t < min) min = t;
            if (t > max) max = t;
        }
        for (int w = 0; w < 10 && i + 1 < count && !nodus_stop_requested(); w++) vTaskDelay(pdMS_TO_TICKS(50));
    }
    char extra[96];
    snprintf(extra, sizeof extra, ",\"sent\":%ld,\"lost\":%ld,\"min\":%ld,\"avg\":%ld,\"max\":%ld", n + lost, lost, min < 0 ? -1 : min, n ? sum / n : -1, max);
    reply_ok(link, id, extra);
}

// ---- roaming log: BSSID changes (and reconnects) of the joined module ----

void cmd_roam(nodus_link_t link, long id, const char *request) {
    long minutes = json_int(request, "minutes", 10);
    if (minutes < 1 || minutes > 30) {
        reply_error(link, id, "bad_args");
        return;
    }
    if (!need_net(link, id)) return;
    int64_t end = esp_timer_get_time() + minutes * 60000000LL, seen = 0, lost_since = 0;
    uint8_t last[6] = {0};
    int last_rssi = 0;
    long events = 0;
    while (esp_timer_get_time() < end && !nodus_stop_requested()) {
        wifi_ap_record_t ap = {0};
        int64_t now = esp_timer_get_time();
        if (joined && esp_wifi_sta_get_ap_info(&ap) == ESP_OK) {
            bool first = seen == 0;
            long gap = first ? 0 : (long)((now - seen) / 1000);
            if (!first && (memcmp(last, ap.bssid, 6) != 0 || gap > 1500)) {
                char line[200];
                snprintf(line, sizeof line,
                         "{\"ev\":\"roam\",\"from\":\"%02x:%02x:%02x:%02x:%02x:%02x\",\"to\":\"%02x:%02x:%02x:%02x:%02x:%02x\","
                         "\"rssi_before\":%d,\"rssi_after\":%d,\"ch\":%d,\"ms\":%ld}",
                         last[0], last[1], last[2], last[3], last[4], last[5], ap.bssid[0], ap.bssid[1], ap.bssid[2], ap.bssid[3],
                         ap.bssid[4], ap.bssid[5], last_rssi, ap.rssi, ap.primary, gap);
                nodus_send(link, line);
                events++;
            }
            memcpy(last, ap.bssid, 6);
            last_rssi = ap.rssi;
            seen = now;
            lost_since = 0;
        } else if (seen) {
            // Dropped: reconnect to the best access point, as a phone would.
            if (now - lost_since > 2000000) {
                esp_wifi_connect();
                lost_since = now;
            }
        }
        vTaskDelay(pdMS_TO_TICKS(250));
    }
    char extra[32];
    snprintf(extra, sizeof extra, ",\"events\":%ld", events);
    reply_ok(link, id, extra);
}
