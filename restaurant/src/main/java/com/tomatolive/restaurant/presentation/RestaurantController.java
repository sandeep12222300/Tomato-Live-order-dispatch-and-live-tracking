package com.tomatolive.restaurant.presentation;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/restaurants")
@Tag(name = "Restaurants", description = "Restaurant and menu management")
public class RestaurantController {

    @GetMapping
    @Operation(summary = "List all open restaurants")
    public ResponseEntity<Void> listOpenRestaurants() {
        return ResponseEntity.noContent().build();
    }
}
