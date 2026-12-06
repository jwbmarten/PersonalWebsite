package com.jake.api.memorycard;

import static com.jake.api.memorycard.IngestFixtures.ALICE;
import static com.jake.api.memorycard.IngestFixtures.DAY;
import static com.jake.api.memorycard.IngestFixtures.T0;
import static com.jake.api.memorycard.IngestFixtures.mapTap;
import static com.jake.api.memorycard.IngestFixtures.message;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.jake.api.repo.games.GameCatalogRepository;
import com.jake.api.repo.games.GameChannelRepository;
import com.jake.api.repo.games.GameFailureRepository;
import com.jake.api.repo.games.GameMessageRepository;
import com.jake.api.repo.games.GamePlayerRepository;
import com.jake.api.repo.games.GameResultRepository;

/**
 * Transaction failure handling, with the database replaced by mocks: deadlocks and lock
 * conflicts retry the whole message a bounded number of times, an outage becomes a 503, and an
 * unexpected error is logged by class and SQLState only.
 */
@ExtendWith(OutputCaptureExtension.class)
class IngestRetryTest {

    private final GameCatalogRepository catalog = mock(GameCatalogRepository.class);
    private final GameMessageRepository messages = mock(GameMessageRepository.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private IngestService service;

    @BeforeEach
    void setUp() {
        when(catalog.findAll()).thenReturn(List.of(ResultValidatorTest.MAPTAP));
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new IngestService(catalog, mock(GameChannelRepository.class), mock(GamePlayerRepository.class),
                messages, mock(GameResultRepository.class), mock(GameFailureRepository.class),
                mock(PlayerEnrollment.class), transactions);
    }

    private IngestApi.Outcome ingestOne() {
        return service.ingest("0.2.0", false, List.of(message(100, ALICE, T0, mapTap(0, DAY, 821)))).get(0);
    }

    @Test
    void aDeadlockRetriesTheWholeMessageAndThenSucceeds() {
        doThrow(new PessimisticLockingFailureException("synthetic deadlock"))
                .doThrow(new CannotAcquireLockException("synthetic"))
                .doNothing()
                .when(messages).lock(100);
        when(messages.isDeleted(100)).thenReturn(true);

        assertThat(ingestOne().status()).isEqualTo("deleted");
        verify(messages, times(3)).lock(100);
        verify(transactions, times(2)).rollback(any());
        verify(transactions, times(1)).commit(any());
    }

    @Test
    void exhaustedRetriesAreARetryableErrorForThatMessage() {
        doThrow(new CannotAcquireLockException("synthetic")).when(messages).lock(anyLong());
        IngestApi.Outcome outcome = ingestOne();
        assertThat(outcome.status()).isEqualTo("error");
        assertThat(outcome.error()).isEqualTo("lock_conflict");
        assertThat(outcome.retryable()).isTrue();
        verify(messages, times(IngestService.MAX_ATTEMPTS)).lock(100);
    }

    @Test
    void anOutageAbortsTheBatchAsUnavailable() {
        doThrow(new CannotGetJdbcConnectionException("synthetic", new SQLException("down", "08001")))
                .when(messages).lock(anyLong());
        assertThatThrownBy(this::ingestOne).isInstanceOf(IngestService.DatabaseUnavailableException.class);

        doNothing().when(messages).lock(anyLong());
        when(transactions.getTransaction(any())).thenThrow(new CannotCreateTransactionException("synthetic"));
        assertThatThrownBy(this::ingestOne).isInstanceOf(IngestService.DatabaseUnavailableException.class);
    }

    @Test
    void anUnexpectedErrorIsReportedWithoutItsMessage(CapturedOutput output) {
        doThrow(new DataIntegrityViolationException("SECRET value 987654321 from a constraint detail",
                new SQLException("SECRET", "23514"))).when(messages).lock(anyLong());
        IngestApi.Outcome outcome = ingestOne();
        assertThat(outcome.error()).isEqualTo("internal_error");
        assertThat(outcome.retryable()).isFalse();
        assertThat(output.getAll()).contains("DataIntegrityViolationException sqlstate=23514")
                .doesNotContain("SECRET").doesNotContain("987654321");
    }
}
