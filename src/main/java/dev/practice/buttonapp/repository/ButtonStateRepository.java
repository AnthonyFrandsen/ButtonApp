package dev.practice.buttonapp.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ButtonStateRepository {

    private final JdbcClient jdbc;

    public ButtonStateRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isPerfect() {
        return jdbc.sql("SELECT perfect FROM button_state WHERE id = 1").query(Boolean.class).single();
    }

    public void setPerfect(boolean perfect) {
        jdbc.sql("UPDATE button_state SET perfect = :p WHERE id = 1 AND perfect IS DISTINCT FROM :p")
            .param("p", perfect)
            .update();
    }
}
