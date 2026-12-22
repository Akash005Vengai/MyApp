package com.lifeos.finance.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Currency;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.lifeos.audit.application.AuditLog;
import com.lifeos.identity.application.SessionIdentity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PersonalLedger {
    private static final String ACCOUNTS = """
            SELECT a.id, a.name, a.currency, a.minor_units, COALESCE(SUM(p.amount), 0) AS balance
            FROM lifeos.finance_accounts a
            LEFT JOIN lifeos.finance_postings p ON p.workspace_id = a.workspace_id AND p.account_id = a.id
            WHERE a.workspace_id = :workspace
            """;
    private static final String ACCOUNT_GROUP = " GROUP BY a.workspace_id, a.id";
    private static final String TRANSACTION_FIELDS = "id, kind, from_account_id, to_account_id, currency, amount, note, posted_at";

    private final JdbcClient database;
    private final AuditLog audit;

    public PersonalLedger(JdbcClient database, AuditLog audit) {
        this.database = database;
        this.audit = audit;
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Ledger get(SessionIdentity identity) {
        var scope = personalWorkspace(identity);
        var accounts = database.sql(ACCOUNTS + ACCOUNT_GROUP + " ORDER BY lower(a.name), a.id")
                .param("workspace", scope.workspace()).query(this::mapAccount).list();
        var recent = database.sql("SELECT " + TRANSACTION_FIELDS + " FROM lifeos.finance_transactions"
                + " WHERE workspace_id = :workspace ORDER BY posted_at DESC, id DESC LIMIT 50")
                .param("workspace", scope.workspace()).query(this::mapTransaction).list();
        return new Ledger(accounts, recent);
    }

    @Transactional
    public Account createAccount(SessionIdentity identity, UUID id, String name, String currency) {
        var scope = personalWorkspace(identity);
        String label = name.strip();
        if (label.isEmpty() || label.length() > 120 || label.indexOf('\0') >= 0) throw new InvalidEntry("Enter an account name");
        var denomination = denomination(currency);
        int inserted = database.sql("""
                INSERT INTO lifeos.finance_accounts (workspace_id, id, name, currency, minor_units)
                VALUES (:workspace, :id, :name, :currency, :minorUnits)
                ON CONFLICT (workspace_id, id) DO NOTHING
                """).param("workspace", scope.workspace()).param("id", id).param("name", label)
                .param("currency", denomination.currency()).param("minorUnits", denomination.minorUnits()).update();
        if (inserted == 1) {
            audit.success(scope.actor(), scope.workspace(), "finance.account.create", "finance_account", id, id.toString());
            return new Account(id, label, currency, BigDecimal.ZERO.setScale(denomination.minorUnits()).toPlainString());
        }
        var existing = database.sql(ACCOUNTS + " AND a.id = :id" + ACCOUNT_GROUP)
                .param("workspace", scope.workspace()).param("id", id).query(this::mapAccount).single();
        if (!existing.name().equals(label) || !existing.currency().equals(currency)) throw new Conflict();
        return existing;
    }

    @Transactional
    public Transaction post(SessionIdentity identity, UUID id, Kind kind, UUID from, UUID to, String amount, String note) {
        var scope = personalWorkspace(identity);
        boolean validAccounts = switch (kind) {
            case INCOME -> from == null && to != null;
            case EXPENSE -> from != null && to == null;
            case TRANSFER -> from != null && to != null && !from.equals(to);
        };
        if (!validAccounts) throw new InvalidEntry("Choose the accounts required for this transaction");
        var currency = accountCurrency(scope.workspace(), from == null ? to : from);
        if (kind == Kind.TRANSFER && !currency.equals(accountCurrency(scope.workspace(), to))) {
            throw new InvalidEntry("Choose accounts with the same currency for a transfer");
        }
        BigDecimal value = amount(amount, currency);
        String memo = note == null || note.isBlank() ? null : note.strip();
        if (memo != null && (memo.length() > 200 || memo.indexOf('\0') >= 0)) throw new InvalidEntry("Enter a note of up to 200 characters");
        var inserted = database.sql("""
                INSERT INTO lifeos.finance_transactions
                    (workspace_id, id, kind, from_account_id, to_account_id, currency, minor_units, amount, note)
                VALUES (:workspace, :id, :kind, :from, :to, :currency, :minorUnits, :amount, :note)
                ON CONFLICT (workspace_id, id) DO NOTHING
                RETURNING
                """ + TRANSACTION_FIELDS).param("workspace", scope.workspace()).param("id", id).param("kind", kind.name())
                .param("from", from).param("to", to).param("currency", currency.currency()).param("minorUnits", currency.minorUnits())
                .param("amount", value).param("note", memo).query(this::mapTransaction).optional();
        if (inserted.isPresent()) {
            audit.success(scope.actor(), scope.workspace(), "finance.transaction.post", "finance_transaction", id, id.toString());
            return inserted.get();
        }
        var existing = database.sql("SELECT " + TRANSACTION_FIELDS + " FROM lifeos.finance_transactions"
                + " WHERE workspace_id = :workspace AND id = :id").param("workspace", scope.workspace()).param("id", id)
                .query(this::mapTransaction).single();
        if (existing.kind() != kind || !Objects.equals(existing.fromAccountId(), from) || !Objects.equals(existing.toAccountId(), to)
                || !existing.amount().equals(value.toPlainString()) || !Objects.equals(existing.note(), memo)) throw new Conflict();
        return existing;
    }

    private Scope personalWorkspace(SessionIdentity identity) {
        return database.sql("""
                SELECT u.id AS actor_id, w.id AS workspace_id FROM lifeos.users u
                JOIN lifeos.workspaces w ON w.owner_id = u.id AND w.kind = 'PERSONAL'
                JOIN lifeos.workspace_members m ON m.workspace_id = w.id AND m.user_id = u.id
                WHERE u.email = :email AND u.status = 'ACTIVE' AND u.auth_version = :version
                FOR SHARE OF u, m
                """).param("email", identity.getUsername()).param("version", identity.authVersion())
                .query((row, number) -> new Scope(row.getObject("actor_id", UUID.class), row.getObject("workspace_id", UUID.class)))
                .optional().orElseThrow(Unavailable::new);
    }

    private Denomination accountCurrency(UUID workspace, UUID account) {
        return database.sql("SELECT currency, minor_units FROM lifeos.finance_accounts WHERE workspace_id = :workspace AND id = :account")
                .param("workspace", workspace).param("account", account)
                .query((row, number) -> new Denomination(row.getString("currency"), row.getInt("minor_units")))
                .optional().orElseThrow(Unavailable::new);
    }

    private Denomination denomination(String code) {
        int minorUnits;
        try {
            minorUnits = Currency.getInstance(code).getDefaultFractionDigits();
        } catch (IllegalArgumentException invalid) {
            throw new InvalidEntry("Enter a supported three-letter currency code");
        }
        if (minorUnits < 0 || minorUnits > 4) throw new InvalidEntry("Enter a supported three-letter currency code");
        return new Denomination(code, minorUnits);
    }

    private BigDecimal amount(String input, Denomination currency) {
        if (!input.matches("[0-9]{1,15}(\\.[0-9]{1,4})?")) throw new InvalidEntry("Enter a positive decimal amount");
        var value = new BigDecimal(input);
        if (value.signum() <= 0) throw new InvalidEntry("Enter an amount greater than zero");
        try {
            return value.setScale(currency.minorUnits(), RoundingMode.UNNECESSARY);
        } catch (ArithmeticException invalid) {
            throw new InvalidEntry("Use at most " + currency.minorUnits() + " decimal places for " + currency.currency());
        }
    }

    private Account mapAccount(ResultSet row, int number) throws SQLException {
        return new Account(row.getObject("id", UUID.class), row.getString("name"), row.getString("currency"),
                row.getBigDecimal("balance").setScale(row.getInt("minor_units")).toPlainString());
    }

    private Transaction mapTransaction(ResultSet row, int number) throws SQLException {
        return new Transaction(row.getObject("id", UUID.class), Kind.valueOf(row.getString("kind")),
                row.getObject("from_account_id", UUID.class), row.getObject("to_account_id", UUID.class), row.getString("currency"),
                row.getBigDecimal("amount").toPlainString(), row.getString("note"), row.getObject("posted_at", OffsetDateTime.class));
    }

    private record Scope(UUID actor, UUID workspace) {}
    private record Denomination(String currency, int minorUnits) {}
    public enum Kind { INCOME, EXPENSE, TRANSFER }
    public record Ledger(List<Account> accounts, List<Transaction> recentTransactions) {}
    public record Account(UUID id, String name, String currency, String balance) {}
    public record Transaction(UUID id, Kind kind, UUID fromAccountId, UUID toAccountId, String currency,
                              String amount, String note, OffsetDateTime postedAt) {}

    public static final class InvalidEntry extends RuntimeException {
        InvalidEntry(String reason) { super(reason); }
    }
    public static final class Unavailable extends RuntimeException {}
    public static final class Conflict extends RuntimeException {}
}
