package com.urlshortener.app.service;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.retry.ExponentialBackoffRetry;
import org.apache.curator.utils.ZKPaths;
import org.apache.zookeeper.CreateMode;
import org.apache.zookeeper.KeeperException;
import org.apache.zookeeper.data.Stat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;

@Component
public class ZooKeeperShortKeySequence {

    private static final Logger log = LoggerFactory.getLogger(ZooKeeperShortKeySequence.class);
    private static final int MAX_CAS_ATTEMPTS = 5;

    private final AtomicLong sequence = new AtomicLong(1);
    private final CuratorFramework client;
    private final String sequencePath;

    public ZooKeeperShortKeySequence(
        @Value("${app.zookeeper.connect-string:localhost:2181}") String connectString,
        @Value("${app.zookeeper.namespace:url-shortener}") String namespace,
        @Value("${app.zookeeper.sequence-path:/sequences/short-keys}") String sequencePath
    ) {
        this.sequencePath = ZKPaths.makePath("/" + namespace, sequencePath);
        this.client = CuratorFrameworkFactory.newClient(connectString, new ExponentialBackoffRetry(1000, 3));
        this.client.start();
        initializeSequenceNode();
    }

    @Bean(destroyMethod = "close")
    public CuratorFramework curatorFramework() {
        return client;
    }

    /**
     * Returns the next value in the distributed sequence using a version-checked
     * compare-and-swap against ZooKeeper, retrying on concurrent writer conflicts.
     * Falls back to a local, per-instance sequence (logged) if ZooKeeper is unreachable.
     */
    public long nextId() {
        for (int attempt = 0; attempt < MAX_CAS_ATTEMPTS; attempt++) {
            try {
                Stat stat = new Stat();
                byte[] data = client.getData().storingStatIn(stat).forPath(sequencePath);
                long nextValue = Long.parseLong(new String(data, StandardCharsets.UTF_8));
                client.setData()
                    .withVersion(stat.getVersion())
                    .forPath(sequencePath, String.valueOf(nextValue + 1).getBytes(StandardCharsets.UTF_8));
                return nextValue;
            } catch (KeeperException.BadVersionException ex) {
                // Another instance updated the node concurrently; retry with fresh data.
            } catch (Exception ex) {
                log.warn(
                    "ZooKeeper sequence unavailable at '{}'; falling back to local in-memory sequence",
                    sequencePath,
                    ex
                );
                return sequence.getAndIncrement();
            }
        }

        log.warn(
            "Exhausted {} CAS attempts against ZooKeeper sequence node '{}'; falling back to local in-memory sequence",
            MAX_CAS_ATTEMPTS,
            sequencePath
        );
        return sequence.getAndIncrement();
    }

    private void initializeSequenceNode() {
        try {
            if (client.checkExists().forPath(sequencePath) == null) {
                client.create()
                    .creatingParentsIfNeeded()
                    .withMode(CreateMode.PERSISTENT)
                    .forPath(sequencePath, "1".getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ex) {
            log.warn(
                "Unable to initialize ZooKeeper sequence node '{}'; will fall back to a local in-memory sequence until it recovers",
                sequencePath,
                ex
            );
        }
    }
}

