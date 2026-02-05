package org.acme.profile;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

@ApplicationScoped
public class ProfileRepository {

    @Inject
    DataSource dataSource;

    public UserProfile getOrCreateByUserId(String userId) {
        UserProfile profile = findByUserId(userId);
        if (profile != null) {
            return profile;
        }

        upsertDefaults(userId);
        return findByUserId(userId);
    }

    public void applyEvent(String userId, ProfileEvent event) {
        // ensure profile exists
        upsertDefaults(userId);

        String type = event != null && event.event() != null ? event.event() : "";
        Integer amount = event != null ? event.amount() : null;

        try (Connection c = dataSource.getConnection()) {
            switch (type) {
                case "ORDER_CREATED" -> {
                    // demo rule: increment orders_count
                    try (PreparedStatement ps = c.prepareStatement(
                            "update user_profile set orders_count = orders_count + 1 where user_id = ?")) {
                        ps.setString(1, userId);
                        ps.executeUpdate();
                    }
                    // demo rule: optionally block if amount too big (just for demo)
                    if (amount != null) {
                        try (PreparedStatement ps = c.prepareStatement(
                                "update user_profile set order_blocked = true where user_id = ? and ? > order_max_amount")) {
                            ps.setString(1, userId);
                            ps.setInt(2, amount);
                            ps.executeUpdate();
                        }
                    }
                }
                case "PAYMENT_FAILED" -> {
                    try (PreparedStatement ps = c.prepareStatement(
                            "update user_profile set failed_payments = failed_payments + 1 where user_id = ?")) {
                        ps.setString(1, userId);
                        ps.executeUpdate();
                    }
                }
                default -> {
                    // ignore unknown events (demo)
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private void upsertDefaults(String userId) {
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement("""
            merge into user_profile key(user_id)
            values (?, 'CARD', 'EUR', 1000, false, 0, 0)
        """)) {
            ps.setString(1, userId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private UserProfile findByUserId(String userId) {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("""
                select payment_method, payment_currency, order_max_amount, order_blocked, orders_count, failed_payments
                from user_profile
                where user_id = ?
             """)) {
            ps.setString(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }

                String method = rs.getString(1);
                String currency = rs.getString(2);
                int maxAmount = rs.getInt(3);
                boolean blocked = rs.getBoolean(4);
                int ordersCount = rs.getInt(5);
                int failedPayments = rs.getInt(6);

                return new UserProfile(
                        userId,
                        new UserProfile.PaymentPreferences(method, currency),
                        new UserProfile.OrderRules(maxAmount, blocked),
                        new UserProfile.History(ordersCount, failedPayments));
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }
}
