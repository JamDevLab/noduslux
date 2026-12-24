// Shared declarations of the NodusLux module firmware. Message format: protocol/README.md.
#pragma once

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#define NODUS_PROTO 1
#define NODUS_LINE_MAX 1024
#define NODUS_OTA_CHUNK 720  // raw bytes per ota_data line: base64 plus the JSON around it stays below NODUS_LINE_MAX

// The link a request came in on; its reply and events go back on the same link.
typedef enum { LINK_UART, LINK_BLE } nodus_link_t;

// main.c
void nodus_on_line(nodus_link_t link, const char *line);  // called by both links for every received line
void nodus_send(nodus_link_t link, const char *json);     // one JSON object, the newline is added here
bool nodus_stop_requested(void);

// proto.c: just enough JSON for flat requests ({"id":1,"cmd":"x","dwell":200,"channels":[1,6]})
bool json_str(const char *json, const char *key, char *out, size_t out_len);
long json_int(const char *json, const char *key, long fallback);
int json_int_array(const char *json, const char *key, int *out, int max);
/* Array of strings (1..32 bytes each) -> out; 0 when the key is missing, -1 when malformed, empty entry, too long or more than max. */
int json_str_array(const char *json, const char *key, char out[][33], int max);
void json_escape(char *out, size_t out_len, const uint8_t *in, size_t in_len);
void reply_ok(nodus_link_t link, long id, const char *extra);  // extra: "" or ",\"count\":3"
void reply_error(nodus_link_t link, long id, const char *code);

// line assembly shared by both links
typedef struct {
    char buf[NODUS_LINE_MAX];
    size_t len;
    bool overflow;  // drop the rest of a too long line
} line_buffer_t;
void line_feed(line_buffer_t *lb, nodus_link_t link, const uint8_t *data, size_t len);

// link_uart.c, link_ble.c
void uart_link_start(void);
void uart_link_write(const char *data, size_t len);
void ble_link_start(const char *name);
void ble_link_write(const char *data, size_t len);
uint32_t ble_link_pin(void);  // for the next Bluetooth pairing; only ever sent over USB
void cmd_blescan(nodus_link_t link, long id, const char *request);  // link_ble.c: advertising capture
void ble_link_set_name(const char *name);  // advertised from the next advertising start on

// cmd_wifi.c
void wifi_init(void);
void cmd_scan(nodus_link_t link, long id);
void cmd_survey(nodus_link_t link, long id, const char *request);
void cmd_ap_start(nodus_link_t link, long id, const char *request);
void cmd_ap_clients(nodus_link_t link, long id);
void ap_stop(void);
bool ap_running(void);
void cmd_pcap(nodus_link_t link, long id, const char *request);
void cmd_beacon(nodus_link_t link, long id, const char *request);

// cmd_net.c
void net_init(void);
bool net_joined(void);
void cmd_join(nodus_link_t link, long id, const char *request);
void cmd_leave(nodus_link_t link, long id);
void cmd_net_status(nodus_link_t link, long id);
void cmd_dhcp(nodus_link_t link, long id, const char *request);
void cmd_iperf(nodus_link_t link, long id, const char *request);
void cmd_wol(nodus_link_t link, long id, const char *request);
void cmd_wlog(nodus_link_t link, long id, const char *request);
void cmd_ping(nodus_link_t link, long id, const char *request);
void cmd_roam(nodus_link_t link, long id, const char *request);

// cmd_ota.c
void cmd_ota_begin(nodus_link_t link, long id, const char *request);
void cmd_ota_data(nodus_link_t link, long id, const char *request);
void cmd_ota_end(nodus_link_t link, long id);
void cmd_ota_abort(nodus_link_t link, long id);
