package chaoslab.integration;

import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.coordinator.FailureDetectorService;
import chaoslab.jms.JmsBrokerManager;
import chaoslab.jms.JmsEventPublisher;
import chaoslab.jms.JmsEventSubscriber;
import chaoslab.model.ChaosEvent;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.model.HeartbeatMessage;
import chaoslab.model.NodeEventType;
import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.rmi.CoordinatorService;
import chaoslab.rmi.CoordinatorServiceImpl;
import chaoslab.udp.UdpHeartbeatReceiver;
import chaoslab.udp.UdpHeartbeatSender;
import org.junit.jupiter.api.Test;

import java.net.DatagramSocket;
import java.net.ServerSocket;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DistributedProtocolsTest {

    @Test
    void realUdpHeartbeatUpdatesFailureDetector() throws Exception {
        int udpPort;
        try (DatagramSocket probe = new DatagramSocket(0)) {
            udpPort = probe.getLocalPort();
        }

        CountDownLatch receivedLatch = new CountDownLatch(1);
        try (FailureDetectorService detector = new FailureDetectorService(
                new FailureDetectorConfig(),
                event -> {
                    if ("Node-1".equals(event.getNodeId()) && event.getType() == NodeEventType.NODE_STARTED) {
                        receivedLatch.countDown();
                    }
                });
             UdpHeartbeatReceiver receiver = new UdpHeartbeatReceiver(udpPort, detector::onHeartbeat);
             UdpHeartbeatSender sender = new UdpHeartbeatSender("127.0.0.1", udpPort)) {

            detector.start();
            receiver.start();
            sender.send(new HeartbeatMessage("Node-1", 1L, System.currentTimeMillis(), 1001L));

            assertTrue(receivedLatch.await(3, TimeUnit.SECONDS));
            NodeInfo node1 = detector.getNodeStatuses().stream()
                    .filter(n -> "Node-1".equals(n.getNodeId()))
                    .findFirst()
                    .orElseThrow();
            assertEquals(NodeState.ACTIVE, node1.getState());
        }
    }

    @Test
    void realRmiRegistryLookupAndRemoteCall() throws Exception {
        int rmiPort;
        try (ServerSocket probe = new ServerSocket(0)) {
            rmiPort = probe.getLocalPort();
        }

        System.setProperty("java.rmi.server.hostname", "127.0.0.1");
        Registry registry = LocateRegistry.createRegistry(rmiPort);
        CoordinatorEngine engine = new CoordinatorEngine();
        CoordinatorServiceImpl impl = new CoordinatorServiceImpl(engine);

        try {
            registry.rebind("ChaosLabTestCoord", impl);
            Registry clientRegistry = LocateRegistry.getRegistry("127.0.0.1", rmiPort);
            CoordinatorService stub = (CoordinatorService) clientRegistry.lookup("ChaosLabTestCoord");

            assertTrue(stub.ping());
            List<NodeInfo> statuses = stub.getNodeStatuses();
            assertEquals(5, statuses.size());
        } finally {
            try {
                registry.unbind("ChaosLabTestCoord");
            } catch (Exception ignored) {
            }
            UnicastRemoteObject.unexportObject(impl, true);
            UnicastRemoteObject.unexportObject(registry, true);
            engine.close();
        }
    }

    @Test
    void realJmsTopicPubSubDeliversNodeEvents() throws Exception {
        int jmsPort;
        try (ServerSocket probe = new ServerSocket(0)) {
            jmsPort = probe.getLocalPort();
        }
        String brokerUrl = "tcp://127.0.0.1:" + jmsPort;
        String topic = "chaoslab.test.events";

        List<ChaosEvent> received = new CopyOnWriteArrayList<>();
        CountDownLatch latch = new CountDownLatch(4);

        try (JmsBrokerManager broker = new JmsBrokerManager(brokerUrl);
             JmsEventSubscriber subscriber = new JmsEventSubscriber(brokerUrl, topic, event -> {
                 received.add(event);
                 latch.countDown();
             });
             JmsEventPublisher publisher = new JmsEventPublisher(brokerUrl, topic)) {

            assertTrue(broker.start());
            assertTrue(subscriber.connect());
            assertTrue(publisher.connect());

            long now = System.currentTimeMillis();
            publisher.publishAsync(new ChaosEvent(now, "Node-3", NodeEventType.NODE_STARTED, "started", -1L, "TEST"));
            publisher.publishAsync(new ChaosEvent(now + 1, "Node-3", NodeEventType.NODE_SUSPECT, "suspect", 3000L, "TEST"));
            publisher.publishAsync(new ChaosEvent(now + 2, "Node-3", NodeEventType.NODE_FAILED, "failed", 5000L, "TEST"));
            publisher.publishAsync(new ChaosEvent(now + 3, "Node-3", NodeEventType.NODE_RECOVERED, "recovered", 5000L, "TEST"));

            assertTrue(latch.await(6, TimeUnit.SECONDS));
            assertEquals(4, received.size());
            assertEquals("JMS_TOPIC", received.get(0).getSourceChannel());
        }
    }
}
