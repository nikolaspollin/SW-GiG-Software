package de.oth.swgigbackend.floor.api;

import de.oth.swgigbackend.floor.application.DiningTableService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.UUID;

/** REST API for the tables of a room (1:N below /rooms/{roomId}) and a paged search over all tables. */
@RestController
@PreAuthorize("hasRole('MANAGER')")
public class DiningTableController {
    private final DiningTableService tableService;

    public DiningTableController(DiningTableService tableService) {
        this.tableService = tableService;
    }

    @GetMapping("/rooms/{roomId}/tables")
    @PreAuthorize("isAuthenticated()")
    public List<TableResponse> getTablesOfRoom(@PathVariable UUID roomId) {
        return tableService.getTablesOfRoom(roomId);
    }

    @GetMapping("/rooms/{roomId}/tables/{tableId}")
    @PreAuthorize("isAuthenticated()")
    public TableResponse getTable(@PathVariable UUID roomId, @PathVariable UUID tableId) {
        return tableService.getTable(roomId, tableId);
    }

    @GetMapping("/tables")
    @PreAuthorize("isAuthenticated()")
    public PagedModel<TableResponse> searchTables(
            @RequestParam(required = false) UUID roomId,
            @RequestParam(required = false) @Min(1) Integer minCapacity,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        // The id makes the order stable when two rooms use the same label.
        var sort = Sort.by(Sort.Order.asc("label").ignoreCase(), Sort.Order.asc("id"));
        return new PagedModel<>(tableService.search(roomId, minCapacity, active, PageRequest.of(page, size, sort)));
    }

    @PostMapping("/rooms/{roomId}/tables")
    public ResponseEntity<TableResponse> createTable(@PathVariable UUID roomId,
                                                     @Valid @RequestBody TableRequest request) {
        var table = tableService.createTable(roomId, request);
        // 201 with a Location header that points to the new table below its room.
        var location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{tableId}")
                .buildAndExpand(table.id()).toUri();
        return ResponseEntity.created(location).body(table);
    }

    @PutMapping("/rooms/{roomId}/tables/{tableId}")
    public TableResponse updateTable(@PathVariable UUID roomId, @PathVariable UUID tableId,
                                     @Valid @RequestBody TableUpdateRequest request) {
        return tableService.updateTable(roomId, tableId, request);
    }

    @DeleteMapping("/rooms/{roomId}/tables/{tableId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void retireTable(@PathVariable UUID roomId, @PathVariable UUID tableId) {
        tableService.retireTable(roomId, tableId);
    }
}
