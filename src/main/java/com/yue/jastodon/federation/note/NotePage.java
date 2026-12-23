package com.yue.jastodon.federation.note;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

record NotePage(List<Note> notes, Optional<NoteCursor> next, Map<UUID, Long> likeCounts) {
}
