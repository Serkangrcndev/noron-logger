package io.noron.collector;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ProcessSnapshotRequest(
        @NotNull @Size(max = 1000) List<@NotNull @Valid ProcessSnapshotItem> processes) {
}
