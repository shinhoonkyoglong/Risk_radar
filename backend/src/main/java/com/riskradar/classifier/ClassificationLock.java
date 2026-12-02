package com.riskradar.classifier;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * 분류는 한 번에 하나만 (합의서 4-4). MySQL {@code GET_LOCK}은 커넥션 단위라, 락 전용 커넥션 하나를
 * {@code GET_LOCK} → 작업 → {@code RELEASE_LOCK} → 반납까지 쥐고 있는다. 작업 자체는 다른 커넥션을 써도 된다.
 * 프로세스가 죽어 커넥션이 끊기면 MySQL이 락을 푼다.
 */
@Slf4j
@Component
class ClassificationLock {

    static final String NAME = "event_classification";

    private final DataSource dataSource;

    ClassificationLock(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** 락을 잡으면 작업 결과, 다른 곳이 실행 중이면 기다리지 않고 empty */
    <T> Optional<T> tryRun(Supplier<T> work) {
        try (Connection connection = dataSource.getConnection()) {
            if (!acquire(connection)) {
                log.info("공시 분류가 이미 실행 중이라 건너뜀");
                return Optional.empty();
            }
            try {
                return Optional.of(work.get());
            } finally {
                release(connection);
            }
        } catch (SQLException e) {
            throw new DataAccessResourceFailureException("분류 락 처리 실패", e);
        }
    }

    private static boolean acquire(Connection connection) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT GET_LOCK(?, 0)")) {
            ps.setString(1, NAME);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) == 1;
            }
        }
    }

    private static void release(Connection connection) {
        try (PreparedStatement ps = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
            ps.setString(1, NAME);
            ps.executeQuery().close();
        } catch (SQLException e) {
            // 풀에 그대로 돌려보내면 락을 쥔 채 남으므로 커넥션을 버린다 (끊기면 MySQL이 락을 푼다)
            log.warn("분류 락 해제 실패, 커넥션을 버림: {}", e.getMessage());
            try {
                connection.abort(Runnable::run);
            } catch (SQLException ignored) {
                // 이미 끊긴 커넥션
            }
        }
    }
}
