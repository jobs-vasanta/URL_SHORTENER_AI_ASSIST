package com.urlshortener.app.service;

import java.util.concurrent.atomic.AtomicLong;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.retry.ExponentialBackoffRetry;
import org.apache.curator.utils.ZKPaths;
import org.apache.zookeeper.CreateMode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;

@Component
public class ZooKeeperShortKeySequence {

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

    public long nextId() {
        try {
            byte[] data = client.getData().forPath(sequencePath);
            long nextValue = Long.parseLong(new String(data));
            client.setData().forPath(sequencePath, String.valueOf(nextValue + 1).getBytes());
            return nextValue;
        } catch (Exception ex) {
            return sequence.getAndIncrement();
        }
    }

    private void initializeSequenceNode() {
        try {
            if (client.checkExists().forPath(sequencePath) == null) {
                client.create().creatingParentsIfNeeded().withMode(CreateMode.PERSISTENT).forPath(sequencePath, "1".getBytes());
            }
        } catch (Exception ex) {
            // Fall back to the in-memory sequence when ZooKeeper is not reachable.
        }
    }
}
