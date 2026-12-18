package dev.practice.buttonapp.service;

import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.repository.AccountRepository;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/** Served from PostgreSQL, so scores may lag live Redis values by up to one flush interval. */
@Service
public class LeaderboardService {

    public record Entry(long rank, String username, long score) {}

    private final AccountRepository accounts;

    public LeaderboardService(AccountRepository accounts) {
        this.accounts = accounts;
    }

    public List<Entry> page(Paging paging) {
        List<AccountRepository.LeaderboardRow> rows = accounts.leaderboard(paging.size(), paging.offset());
        List<Entry> entries = new ArrayList<>(rows.size());
        long rank = paging.offset();
        for (AccountRepository.LeaderboardRow row : rows) {
            entries.add(new Entry(++rank, row.username(), row.score()));
        }
        return entries;
    }

    public long total() {
        return accounts.countByStatus(AccountStatus.ACTIVE);
    }
}
