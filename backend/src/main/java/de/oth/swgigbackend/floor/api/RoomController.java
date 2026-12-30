package de.oth.swgigbackend.floor.api;

import de.oth.swgigbackend.floor.application.RoomService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.UUID;

/** REST API for the rooms of the restaurant: all staff may read them, only managers may change them. */
@RestController
@RequestMapping("/rooms")
@PreAuthorize("hasRole('MANAGER')")
public class RoomController {
    private final RoomService roomService;

    public RoomController(RoomService roomService) {
        this.roomService = roomService;
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public List<RoomResponse> getRooms(@RequestParam(required = false) Boolean active) {
        return roomService.getRooms(active);
    }

    @GetMapping("/{roomId}")
    @PreAuthorize("isAuthenticated()")
    public RoomResponse getRoom(@PathVariable UUID roomId) {
        return roomService.getRoom(roomId);
    }

    @PostMapping
    public ResponseEntity<RoomResponse> createRoom(@Valid @RequestBody RoomRequest request) {
        var room = roomService.createRoom(request);
        // 201 with a Location header that points to the new room.
        var location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{roomId}")
                .buildAndExpand(room.id()).toUri();
        return ResponseEntity.created(location).body(room);
    }

    @PutMapping("/{roomId}")
    public RoomResponse updateRoom(@PathVariable UUID roomId, @Valid @RequestBody RoomUpdateRequest request) {
        return roomService.updateRoom(roomId, request);
    }

    @DeleteMapping("/{roomId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void retireRoom(@PathVariable UUID roomId) {
        roomService.retireRoom(roomId);
    }
}
