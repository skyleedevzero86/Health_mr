package com.sleekydz86.app.flow;

import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

@EnabledOnMySqlTarget
class PaymentCompletedMailMySqlTest extends FeePaymentMySqlTestSupport {

    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource pool;

    @Test
    @DisplayName("완납 저장이 확정되지 못하고 되돌아가면 완납 안내 메일을 보내지 않고 다시 완납하면 한 번만 보낸다")
    void rolledBackCompletionSendsNothing() {
        // given
        Bill bill = quietBill();

        // when
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            complete(bill.paymentId(), 2_000, 2_000);
            status.setRollbackOnly();
        });
        String rolledBack = payment(bill.paymentId());
        verify(mailSender, after(1_000).never()).send(any(SimpleMailMessage.class));
        complete(bill.paymentId(), 2_000, 2_000);

        // then
        assertThat(rolledBack).isEqualTo("UNPAID:10000:2000:0:2000");
        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, timeout(5_000)).send(mail.capture());
        assertThat(mail.getValue().getSubject()).isEqualTo("결제 완료 안내");
        assertThat(mail.getValue().getText()).contains("남도현님", "- 결제 금액: 2,000원", "- 결제 수단: CASH");
    }

    @Test
    @DisplayName("메일 서버가 답하지 않아도 완납은 바로 끝나고 수납 행을 잠그거나 데이터베이스 연결을 쥐지 않는다")
    void silentMailServerDoesNotHoldPayment() throws Exception {
        // given
        Bill bill = quietBill();
        CountDownLatch sending = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        doAnswer(call -> {
            sending.countDown();
            return answer.await(30, TimeUnit.SECONDS);
        }).when(mailSender).send(any(SimpleMailMessage.class));

        // when
        CompletableFuture<Void> collecting = CompletableFuture.runAsync(() -> inHome(() -> complete(bill.paymentId(), 2_000, 2_000)));
        boolean reached = sending.await(10, TimeUnit.SECONDS);
        boolean answered = finishes(collecting);
        boolean locked = isLocked(bill.paymentId());
        int held = pool.unwrap(HikariDataSource.class).getHikariPoolMXBean().getActiveConnections();
        String stored = payment(bill.paymentId());
        answer.countDown();
        collecting.get(30, TimeUnit.SECONDS);

        // then
        assertThat(reached).isTrue();
        assertThat(answered).as("메일을 기다리지 않고 답한다").isTrue();
        assertThat(locked).as("수납 행 잠금").isFalse();
        assertThat(held).as("쓰는 중인 연결").isZero();
        assertThat(stored).isEqualTo("PAID:10000:2000:2000:0");
    }

    @Test
    @DisplayName("메일 서버가 거절해도 완납과 거래 기록은 그대로 남는다")
    void refusedMailKeepsPayment() {
        // given
        Bill bill = quietBill();
        doThrow(new MailSendException("거절")).when(mailSender).send(any(SimpleMailMessage.class));

        // when
        Throwable thrown = catchThrowable(() -> complete(bill.paymentId(), 2_000, 2_000));

        // then
        verify(mailSender, timeout(5_000)).send(any(SimpleMailMessage.class));
        assertThat(thrown).isNull();
        assertThat(payment(bill.paymentId())).isEqualTo("PAID:10000:2000:2000:0");
        assertThat(collected(bill.paymentId())).isEqualTo(2_000);
    }

    @Test
    @DisplayName("같은 수납의 완납을 여덟 번 한꺼번에 보내도 돈은 한 번 받고 안내 메일도 한 통만 나간다")
    void eightCompletionsSendOneMail() throws Exception {
        // given
        Bill bill = quietBill();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(8);

        // when
        List<Future<Throwable>> sent = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            sent.add(workers.submit(() -> {
                start.await();
                return catchThrowable(() -> inHome(() -> complete(bill.paymentId(), 2_000, 2_000)));
            }));
        }
        start.countDown();
        for (Future<Throwable> one : sent) {
            assertThat(one.get(60, TimeUnit.SECONDS)).isNull();
        }
        workers.shutdown();

        // then
        assertThat(collected(bill.paymentId())).isEqualTo(2_000);
        verify(mailSender, after(1_500).times(1)).send(any(SimpleMailMessage.class));
    }

    private Bill quietBill() {
        Bill bill = bill(10_000);
        until(() -> payment(bill.paymentId()).startsWith("UNPAID"));
        clearInvocations(mailSender);
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
        return bill;
    }

    private static boolean finishes(CompletableFuture<Void> work) throws Exception {
        try {
            work.get(3, TimeUnit.SECONDS);
            return true;
        } catch (TimeoutException waiting) {
            return false;
        }
    }

    private boolean isLocked(Long paymentId) {
        try {
            jdbc.queryForObject("SELECT payment_id FROM payment WHERE payment_id = ? FOR UPDATE NOWAIT", Long.class, paymentId);
            return false;
        } catch (UncategorizedSQLException waiting) {
            assertThat(waiting.getSQLException().getErrorCode()).isEqualTo(3572);
            return true;
        }
    }
}
