package org.acme.profile;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

@ApplicationScoped
public class ProfileDbInitializer {

    @Inject
    DataSource dataSource;

    void init(@Observes StartupEvent ev) {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate("""
                create table if not exists user_profile (
                  user_id varchar(255) primary key,
                  payment_method varchar(32) not null,
                  payment_currency varchar(8) not null,
                  order_max_amount int not null,
                  order_blocked boolean not null,
                  orders_count int not null,
                  failed_payments int not null
                )
            """);
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }
}
