// What Swift can call. See core/src/lib.rs for what goes in and comes out.
#ifndef RUSTTUBE_H
#define RUSTTUBE_H

#include <stddef.h>
#include <stdint.h>

typedef struct {
    uint8_t *_Nullable data;
    size_t len;
} RTBytes;

void rt_free(RTBytes bytes);

RTBytes rt_request(const uint8_t *_Nullable data, size_t len);
RTBytes rt_feed(const uint8_t *_Nullable data, size_t len);
RTBytes rt_mine(const uint8_t *_Nullable data, size_t len);
RTBytes rt_shorts(const uint8_t *_Nullable data, size_t len);
RTBytes rt_script(const uint8_t *_Nullable data, size_t len);
RTBytes rt_app(const uint8_t *_Nullable data, size_t len);
RTBytes rt_code(const uint8_t *_Nullable data, size_t len);
RTBytes rt_key(const uint8_t *_Nullable data, size_t len);
RTBytes rt_stamp(const uint8_t *_Nullable data, size_t len);
RTBytes rt_history(const uint8_t *_Nullable data, size_t len);
RTBytes rt_report(const uint8_t *_Nullable data, size_t len);
RTBytes rt_votes(const uint8_t *_Nullable data, size_t len);
RTBytes rt_captions(const uint8_t *_Nullable data, size_t len);
RTBytes rt_pauses(const uint8_t *_Nullable data, size_t len);
RTBytes rt_plan(const uint8_t *_Nullable data, size_t len);
RTBytes rt_standing(const uint8_t *_Nullable data, size_t len);
RTBytes rt_comments(const uint8_t *_Nullable data, size_t len);
RTBytes rt_written(const uint8_t *_Nullable data, size_t len);
RTBytes rt_newest(const uint8_t *_Nullable data, size_t len);
RTBytes rt_saves(const uint8_t *_Nullable data, size_t len);
RTBytes rt_saved(const uint8_t *_Nullable data, size_t len);
RTBytes rt_watch(const uint8_t *_Nullable data, size_t len);
RTBytes rt_player(const uint8_t *_Nullable data, size_t len);
RTBytes rt_master(const uint8_t *_Nullable data, size_t len);
RTBytes rt_quality(const uint8_t *_Nullable data, size_t len);
RTBytes rt_pieces(const uint8_t *_Nullable data, size_t len);
RTBytes rt_logo(const uint8_t *_Nullable data, size_t len);
RTBytes rt_pictures(const uint8_t *_Nullable data, size_t len);
RTBytes rt_mix(const uint8_t *_Nullable data, size_t len);
RTBytes rt_starts(const uint8_t *_Nullable data, size_t len);
RTBytes rt_fresh(const uint8_t *_Nullable data, size_t len);
RTBytes rt_suggestions(const uint8_t *_Nullable data, size_t len);
RTBytes rt_visitor(const uint8_t *_Nullable data, size_t len);
RTBytes rt_theme(const uint8_t *_Nullable data, size_t len);
RTBytes rt_seed(const uint8_t *_Nullable data, size_t len);
RTBytes rt_issue(const uint8_t *_Nullable data, size_t len);
RTBytes rt_glow(const uint8_t *_Nullable data, size_t len);

#endif
