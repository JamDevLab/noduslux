// Bluetooth LE link: Nordic UART Service on the NimBLE host (UUIDs in protocol/README.md).
#include <string.h>

#include "freertos/FreeRTOS.h"
#include "esp_random.h"
#include "esp_timer.h"
#include "freertos/queue.h"
#include "freertos/task.h"
#include "host/ble_hs.h"
#include "host/util/util.h"
#include "nimble/nimble_port.h"
#include "nimble/nimble_port_freertos.h"
#include "nodus.h"
#include "nvs.h"
#include "services/gap/ble_svc_gap.h"
#include "services/gatt/ble_svc_gatt.h"

// 6e40000x-b5a3-f393-e0a9-e50e24dcca9e, bytes in little-endian order.
#define NUS_UUID(x) BLE_UUID128_INIT(0x9e, 0xca, 0xdc, 0x24, 0x0e, 0xe5, 0xa9, 0xe0, 0x93, 0xf3, 0xa3, 0xb5, x, 0x00, 0x40, 0x6e)
static const ble_uuid128_t svc_uuid = NUS_UUID(0x01);
static const ble_uuid128_t rx_uuid = NUS_UUID(0x02);
static const ble_uuid128_t tx_uuid = NUS_UUID(0x03);

static uint16_t tx_handle;
static uint16_t conn = BLE_HS_CONN_HANDLE_NONE;
static uint16_t mtu = 23;
static bool subscribed;
static uint8_t own_addr_type;
static char device_name[32];
static line_buffer_t lb;

// Pairing PIN (protocol/README.md, "Pairing"). Each attempt tells the other side how many leading bits were
// right, and a listener learns the whole PIN of a successful one, so no PIN lives longer than that.
#define PIN_MAX_ATTEMPTS 3
static volatile uint32_t pin;
static int pin_attempts;
static bool pairing;

void ble_store_config_init(void);  // NimBLE has no header for it

static void new_pin(void) {
    pin = esp_random() % 1000000;
    pin_attempts = 0;
    nvs_handle_t h;
    if (nvs_open("nodus", NVS_READWRITE, &h) != ESP_OK) return;
    if (nvs_set_u32(h, "pin", pin) == ESP_OK) nvs_commit(h);
    nvs_close(h);
}

static void load_pin(void) {
    nvs_handle_t h;
    uint32_t stored;
    esp_err_t err = nvs_open("nodus", NVS_READONLY, &h);
    if (err == ESP_OK) {
        err = nvs_get_u32(h, "pin", &stored);
        nvs_close(h);
    }
    if (err == ESP_OK) pin = stored;
    else new_pin();
}

uint32_t ble_link_pin(void) { return pin; }

static int rx_access(uint16_t conn_handle, uint16_t attr_handle, struct ble_gatt_access_ctxt *ctxt, void *arg) {
    if (ctxt->op != BLE_GATT_ACCESS_OP_WRITE_CHR) return BLE_ATT_ERR_UNLIKELY;
    uint8_t buf[256];
    uint16_t len = 0;
    if (ble_hs_mbuf_to_flat(ctxt->om, buf, sizeof buf, &len) != 0) return BLE_ATT_ERR_INVALID_ATTR_VALUE_LEN;
    line_feed(&lb, LINK_BLE, buf, len);
    return 0;
}

// TX only notifies; reads are not offered.
static int tx_access(uint16_t conn_handle, uint16_t attr_handle, struct ble_gatt_access_ctxt *ctxt, void *arg) {
    return BLE_ATT_ERR_UNLIKELY;
}

static const struct ble_gatt_svc_def services[] = {
    {
        .type = BLE_GATT_SVC_TYPE_PRIMARY,
        .uuid = &svc_uuid.u,
        .characteristics = (struct ble_gatt_chr_def[]){
            {.uuid = &rx_uuid.u, .access_cb = rx_access, 
             .flags = BLE_GATT_CHR_F_WRITE | BLE_GATT_CHR_F_WRITE_NO_RSP | BLE_GATT_CHR_F_WRITE_ENC | BLE_GATT_CHR_F_WRITE_AUTHEN},
            {.uuid = &tx_uuid.u, .access_cb = tx_access, .val_handle = &tx_handle,
             .flags = BLE_GATT_CHR_F_NOTIFY | BLE_GATT_CHR_F_NOTIFY_INDICATE_ENC | BLE_GATT_CHR_F_NOTIFY_INDICATE_AUTHEN},
            {0},
        },
    },
    {0},
};

static int gap_event(struct ble_gap_event *event, void *arg);

static void advertise(void) {
    // The service UUID goes in the advert (the app filters on it), the name in the scan response.
    struct ble_hs_adv_fields adv = {0};
    adv.flags = BLE_HS_ADV_F_DISC_GEN | BLE_HS_ADV_F_BREDR_UNSUP;
    adv.uuids128 = &svc_uuid;
    adv.num_uuids128 = 1;
    adv.uuids128_is_complete = 1;
    ble_gap_adv_set_fields(&adv);

    struct ble_hs_adv_fields rsp = {0};
    rsp.name = (const uint8_t *)device_name;
    rsp.name_len = strlen(device_name);
    rsp.name_is_complete = 1;
    ble_gap_adv_rsp_set_fields(&rsp);

    struct ble_gap_adv_params params = {0};
    params.conn_mode = BLE_GAP_CONN_MODE_UND;
    params.disc_mode = BLE_GAP_DISC_MODE_GEN;
    ble_gap_adv_start(own_addr_type, NULL, BLE_HS_FOREVER, &params, gap_event, NULL);
}

static int gap_event(struct ble_gap_event *event, void *arg) {
    switch (event->type) {
        case BLE_GAP_EVENT_CONNECT:
            if (event->connect.status == 0) {
                conn = event->connect.conn_handle;
                lb.len = 0;
                pairing = false;
            } else {
                advertise();
            }
            break;
        case BLE_GAP_EVENT_DISCONNECT:
            conn = BLE_HS_CONN_HANDLE_NONE;
            subscribed = false;
            mtu = 23;
            advertise();
            break;
        case BLE_GAP_EVENT_SUBSCRIBE:
            if (event->subscribe.attr_handle == tx_handle) subscribed = event->subscribe.cur_notify;
            break;
        case BLE_GAP_EVENT_PASSKEY_ACTION:
            if (event->passkey.params.action == BLE_SM_IOACT_DISP) {
                struct ble_sm_io io = {.action = BLE_SM_IOACT_DISP, .passkey = pin};
                pairing = true;
                // Replaced before the last attempt is answered, so dropping the link does not save the PIN.
                if (++pin_attempts >= PIN_MAX_ATTEMPTS) new_pin();
                ble_sm_inject_io(event->passkey.conn_handle, &io);
            }
            break;
        case BLE_GAP_EVENT_ENC_CHANGE:
            if (pairing && event->enc_change.status == 0) new_pin();
            pairing = false;
            break;
        case BLE_GAP_EVENT_REPEAT_PAIRING: {
            // The phone forgot the module: drop the old bond, the new pairing needs the PIN again.
            struct ble_gap_conn_desc desc;
            if (ble_gap_conn_find(event->repeat_pairing.conn_handle, &desc) == 0) ble_store_util_delete_peer(&desc.peer_id_addr);
            return BLE_GAP_REPEAT_PAIRING_RETRY;
        }
        case BLE_GAP_EVENT_MTU:
            mtu = event->mtu.value;
            break;
        case BLE_GAP_EVENT_ADV_COMPLETE:
            advertise();
            break;
        default:
            break;
    }
    return 0;
}

static void on_sync(void) {
    ble_hs_util_ensure_addr(0);
    ble_hs_id_infer_auto(0, &own_addr_type);
    advertise();
}

static void host_task(void *arg) {
    nimble_port_run();
    nimble_port_freertos_deinit();
}

void ble_link_start(const char *name) {
    strlcpy(device_name, name, sizeof device_name);
    ESP_ERROR_CHECK(nimble_port_init());
    load_pin();  // after the radio start: only then esp_random() is a true random source
    ble_hs_cfg.sync_cb = on_sync;
    ble_hs_cfg.store_status_cb = ble_store_util_status_rr;  // a fourth phone replaces the oldest bond
    ble_hs_cfg.sm_io_cap = BLE_SM_IO_CAP_DISP_ONLY;
    ble_hs_cfg.sm_bonding = 1;
    ble_hs_cfg.sm_mitm = 1;
    ble_hs_cfg.sm_sc = 1;
    ble_hs_cfg.sm_sc_only = 1;
    ble_hs_cfg.sm_our_key_dist = BLE_SM_PAIR_KEY_DIST_ENC | BLE_SM_PAIR_KEY_DIST_ID;
    ble_hs_cfg.sm_their_key_dist = BLE_SM_PAIR_KEY_DIST_ENC | BLE_SM_PAIR_KEY_DIST_ID;
    ble_svc_gap_init();
    ble_svc_gatt_init();
    ble_gatts_count_cfg(services);
    ble_gatts_add_svcs(services);
    ble_svc_gap_device_name_set(name);
    ble_store_config_init();
    nimble_port_freertos_init(host_task);
}

void ble_link_set_name(const char *name) {
    strlcpy(device_name, name, sizeof device_name);
    ble_svc_gap_device_name_set(device_name);
    // Advertising only runs without a connection; restart it so the new name shows at once.
    if (conn == BLE_HS_CONN_HANDLE_NONE && ble_gap_adv_active()) {
        ble_gap_adv_stop();
        advertise();
    }
}

void ble_link_write(const char *data, size_t len) {
    size_t chunk = mtu > 3 ? mtu - 3 : 20;
    for (size_t off = 0; off < len && conn != BLE_HS_CONN_HANDLE_NONE && subscribed;) {
        size_t n = len - off < chunk ? len - off : chunk;
        struct os_mbuf *om = ble_hs_mbuf_from_flat(data + off, n);
        // Out of buffers while the radio is busy: wait a little and retry (up to ~0.5 s).
        int tries = 0;
        while (!om && tries++ < 50) {
            vTaskDelay(pdMS_TO_TICKS(10));
            om = ble_hs_mbuf_from_flat(data + off, n);
        }
        if (!om || ble_gatts_notify_custom(conn, tx_handle, om) != 0) return;  // the app re-requests on timeout
        off += n;
    }
}

// ---- advertising capture: every advertisement the module hears, as events ----

typedef struct {
    uint8_t addr[6], type, evt, len;
    int8_t rssi;
    uint8_t d[31];
} adv_t;

static QueueHandle_t adv_queue;
static volatile uint32_t adv_dropped;

static int disc_event(struct ble_gap_event *event, void *arg) {
    if (event->type != BLE_GAP_EVENT_DISC) return 0;
    static adv_t a;  // only the host task calls this
    memcpy(a.addr, event->disc.addr.val, 6);
    a.type = event->disc.addr.type;
    a.evt = event->disc.event_type;
    a.rssi = event->disc.rssi;
    a.len = event->disc.length_data > 31 ? 31 : event->disc.length_data;
    memcpy(a.d, event->disc.data, a.len);
    if (xQueueSend(adv_queue, &a, 0) != pdTRUE) adv_dropped++;  // the link is slower than the air
    return 0;
}

void cmd_blescan(nodus_link_t link, long id, const char *request) {
    long seconds = json_int(request, "seconds", 20), max = json_int(request, "max", 500), active = json_int(request, "active", 0);
    if (seconds < 1 || seconds > 120 || max < 1 || max > 5000) {
        reply_error(link, id, "bad_args");
        return;
    }
    if (!adv_queue) adv_queue = xQueueCreate(16, sizeof(adv_t));
    xQueueReset(adv_queue);
    adv_dropped = 0;
    struct ble_gap_disc_params params = {.passive = !active, .filter_duplicates = 0};
    if (ble_gap_disc(own_addr_type, BLE_HS_FOREVER, &params, disc_event, NULL) != 0) {
        reply_error(link, id, "failed");
        return;
    }
    static adv_t a;
    char line[200];
    long count = 0;
    int64_t end = esp_timer_get_time() + seconds * 1000000LL;
    while (count < max && esp_timer_get_time() < end && !nodus_stop_requested()) {
        if (xQueueReceive(adv_queue, &a, pdMS_TO_TICKS(100)) != pdTRUE) continue;
        int n = snprintf(line, sizeof line, "{\"ev\":\"adv\",\"t\":%lu,\"a\":\"%02x:%02x:%02x:%02x:%02x:%02x\",\"at\":%u,\"et\":%u,\"rssi\":%d,\"d\":\"",
                         (unsigned long)(esp_timer_get_time() / 1000), a.addr[5], a.addr[4], a.addr[3], a.addr[2], a.addr[1], a.addr[0], a.type, a.evt, a.rssi);
        for (int i = 0; i < a.len; i++) n += snprintf(line + n, sizeof line - n, "%02x", a.d[i]);
        snprintf(line + n, sizeof line - n, "\"}");
        nodus_send(link, line);
        count++;
    }
    ble_gap_disc_cancel();
    char extra[48];
    snprintf(extra, sizeof extra, ",\"count\":%ld,\"dropped\":%lu", count, (unsigned long)adv_dropped);
    reply_ok(link, id, extra);
}
