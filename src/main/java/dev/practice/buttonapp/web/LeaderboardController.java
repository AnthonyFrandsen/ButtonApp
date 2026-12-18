package dev.practice.buttonapp.web;

import dev.practice.buttonapp.service.LeaderboardService;
import dev.practice.buttonapp.service.Paging;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/leaderboard")
@Tag(name = "Button")
public class LeaderboardController {

    private final LeaderboardService leaderboard;

    public LeaderboardController(LeaderboardService leaderboard) {
        this.leaderboard = leaderboard;
    }

    @GetMapping
    @ErrorResponses({400})
    @Operation(
            summary = "Leaderboard of active users",
            description = "Sorted by score descending, then username ascending. Scores may lag by up to 10 seconds.")
    public PageResponse<LeaderboardService.Entry> list(
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        Paging paging = Paging.of(page, size);
        return new PageResponse<>(leaderboard.page(paging), paging.page(), paging.size(), leaderboard.total());
    }
}
