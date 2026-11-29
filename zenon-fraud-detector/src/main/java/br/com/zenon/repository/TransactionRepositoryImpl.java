package br.com.zenon.repository;

import br.com.zenon.config.ConnectionFactory;
import br.com.zenon.fraud.Transaction;
import br.com.zenon.reader.CsvReader;
import br.com.zenon.reader.CsvReaderWithStream;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static java.util.Objects.nonNull;

public class TransactionRepositoryImpl implements TransactionRepository {

    public static final Integer SIZE_BATCH = 1_000;

    @Override
    public List<Transaction> findAll() {
        List<Transaction> transactions = new ArrayList<>(10_000_000);
        try (Connection connection = ConnectionFactory.getConnection();
             PreparedStatement ps = connection.prepareStatement(selectBuilder())
        ) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    transactions.add(Transaction.creatTransaction(rs));
                }

            }

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return transactions;
    }

    @Override
    public Optional<Transaction> findByName(String name) {
        try (Connection connection = ConnectionFactory.getConnection();
             PreparedStatement ps = connection.prepareStatement(selectBuilder("name_origin"))
        ) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(Transaction.creatTransaction(rs));
                }

            }

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return Optional.empty();
    }

    @Override
    public void saveAll(String fileName, Integer limit) {
        try (
             ExecutorService executors = Executors.newFixedThreadPool(10);
             Stream<String> transactions = CsvReaderWithStream.readCsv(fileName)
        ) {
            List<String> batch = new ArrayList<>(SIZE_BATCH);


            transactions.forEach(transaction -> {
                batch.add(transaction);
                if(SIZE_BATCH.equals(batch.size())){
                    List<String> currentBatch = new ArrayList<>(batch);
                    executors.submit(()-> saveBatch(currentBatch));
                    batch.clear();
                }
            });

            if(!batch.isEmpty()){
                List<String> currentBatch = new ArrayList<>(batch);
                executors.submit(()-> saveBatch(currentBatch));
            }


        } catch (Exception e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        }
    }
    private void saveBatch(List<String> transactions) {
        try (Connection connection = ConnectionFactory.getConnection();
             PreparedStatement ps = connection.prepareStatement(insertBuilder())
        ) {
            connection.setAutoCommit(false);
            transactions.forEach(transaction -> {
                try {
                    Transaction.prepareteTransaction(ps, transaction);
                    ps.addBatch();
                } catch (SQLException e) {
                    throw new RuntimeException(e);
                }
            });

            ps.executeBatch();
            connection.commit();
            connection.setAutoCommit(true);

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }



    private String selectBuilder(String... attributes) {
        StringBuilder sb = new StringBuilder();
        sb.append("""
                 SELECT id, step, type, amount, name_origin, old_balance_origin,
                        new_balance_origin, name_recipient, old_balance_recipient, new_balance_recipient,
                        is_fraud, is_flagged_fraud
                        FROM zenon.transactions
                """);
        if (nonNull(attributes) && attributes.length > 0) {
            sb.append(
                    Arrays.stream(attributes)
                            .map(a -> a + " = ?")
                            .collect(Collectors.joining(" AND ", " WHERE ", ""))
            );
        }

        return sb.toString();
    }

    private String insertBuilder() {
        return """
                 INSERT INTO zenon.transactions
                  (step, type, amount, name_origin, old_balance_origin,
                        new_balance_origin, name_recipient, old_balance_recipient, new_balance_recipient,
                        is_fraud, is_flagged_fraud)
                  VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """;
    }
}
