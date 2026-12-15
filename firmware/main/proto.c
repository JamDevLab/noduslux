// Minimal JSON reading and writing for the flat messages of protocol/README.md.
// shortcut: no general JSON parser (no nesting, no unicode escapes), enough for protocol 1; use cJSON if requests get nested.
#include <ctype.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "nodus.h"

// Position right after `"key":` (and spaces), or NULL.
static const char *find_value(const char *json, const char *key) {
    size_t klen = strlen(key);
    for (const char *p = strchr(json, '"'); p; p = strchr(p + 1, '"')) {
        if (strncmp(p + 1, key, klen) != 0 || p[1 + klen] != '"') continue;
        const char *q = p + 2 + klen;
        while (isspace((unsigned char)*q)) q++;
        if (*q != ':') continue;
        q++;
        while (isspace((unsigned char)*q)) q++;
        return q;
    }
    return NULL;
}

bool json_str(const char *json, const char *key, char *out, size_t out_len) {
    const char *p = find_value(json, key);
    if (!p || *p != '"' || out_len == 0) return false;
    size_t n = 0;
    for (p++; *p && *p != '"'; p++) {
        char c = *p;
        if (c == '\\' && p[1]) {
            p++;
            c = *p == 'n' ? '\n' : *p == 't' ? '\t' : *p;  // \" \\ \/ stay as the character
        }
        if (n + 1 < out_len) out[n++] = c;
    }
    out[n] = '\0';
    return *p == '"';
}

long json_int(const char *json, const char *key, long fallback) {
    const char *p = find_value(json, key);
    if (!p) return fallback;
    char *end;
    long v = strtol(p, &end, 10);
    return end == p ? fallback : v;
}

int json_int_array(const char *json, const char *key, int *out, int max) {
    const char *p = find_value(json, key);
    if (!p || *p != '[') return 0;
    int n = 0;
    p++;
    while (*p && *p != ']' && n < max) {
        char *end;
        long v = strtol(p, &end, 10);
        if (end == p) {
            p++;  // skip ',' and spaces
            continue;
        }
        out[n++] = (int)v;
        p = end;
    }
    return n;
}

int json_str_array(const char *json, const char *key, char out[][33], int max) {
    const char *p = find_value(json, key);
    if (!p) return 0;
    if (*p != '[') return -1;
    int n = 0;
    for (p++;;) {
        while (*p == ',' || isspace((unsigned char)*p)) p++;
        if (*p == ']') return n;
        if (*p != '"' || n >= max) return -1;
        size_t len = 0;
        for (p++; *p && *p != '"'; p++) {
            char c = *p;
            if (c == '\\' && p[1]) c = *++p;
            if (len >= 32) return -1;  // SSIDs are at most 32 bytes
            out[n][len++] = c;
        }
        if (*p != '"' || len == 0) return -1;
        out[n++][len] = '\0';
        p++;
    }
}

void json_escape(char *out, size_t out_len, const uint8_t *in, size_t in_len) {
    size_t n = 0;
    for (size_t i = 0; i < in_len && in[i] && n + 7 < out_len; i++) {
        uint8_t c = in[i];
        if (c == '"' || c == '\\') {
            out[n++] = '\\';
            out[n++] = (char)c;
        } else if (c < 0x20) {
            n += (size_t)snprintf(out + n, out_len - n, "\\u%04x", c);
        } else {
            out[n++] = (char)c;  // UTF-8 bytes pass through; invalid ones are replaced by the app
        }
    }
    out[n] = '\0';
}

void reply_ok(nodus_link_t link, long id, const char *extra) {
    char line[NODUS_LINE_MAX];
    snprintf(line, sizeof line, "{\"id\":%ld,\"ok\":true%s}", id, extra ? extra : "");
    nodus_send(link, line);
}

void reply_error(nodus_link_t link, long id, const char *code) {
    char line[96];
    snprintf(line, sizeof line, "{\"id\":%ld,\"ok\":false,\"error\":\"%s\"}", id, code);
    nodus_send(link, line);
}

void line_feed(line_buffer_t *lb, nodus_link_t link, const uint8_t *data, size_t len) {
    for (size_t i = 0; i < len; i++) {
        uint8_t c = data[i];
        if (c == '\n') {
            if (!lb->overflow) {
                if (lb->len > 0 && lb->buf[lb->len - 1] == '\r') lb->len--;
                lb->buf[lb->len] = '\0';
                if (lb->len > 0) nodus_on_line(link, lb->buf);
            }
            lb->len = 0;
            lb->overflow = false;
        } else if (lb->len + 1 < sizeof lb->buf) {
            lb->buf[lb->len++] = (char)c;
        } else {
            lb->overflow = true;
        }
    }
}
