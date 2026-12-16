/*
 * Copyright (c) 2010-2025 Contributors to the openHAB project
 *
 * See the NOTICE file(s) distributed with this work for additional
 * information.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.androidnotifications.internal.androidtvnotifications;

import static org.openhab.binding.androidnotifications.internal.AndroidNotificationsBindingConstants.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.imageio.ImageIO;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.client.HttpClient;
import org.eclipse.jetty.client.ContentResponse;
import org.eclipse.jetty.client.MultiPartRequestContent;
import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.client.StringRequestContent;
import org.eclipse.jetty.http.HttpFields;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.http.HttpMethod;
import org.eclipse.jetty.http.MultiPart;
import org.openhab.binding.androidnotifications.internal.StreamServerHandler;
import org.openhab.binding.androidnotifications.internal.action.AndroidNotificationActions;
import org.openhab.core.OpenHAB;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.library.types.StringType;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.binding.BaseThingHandler;
import org.openhab.core.thing.binding.ThingHandlerService;
import org.openhab.core.types.Command;
import org.openhab.core.types.RefreshType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.timeout.IdleStateHandler;

/**
 * The {@link AndroidTvNotificationsDisplayHandler} is responsible for handling commands, which are
 * sent to one of the channels.
 *
 * @author MatthewSkinner - Initial contribution
 */
@NonNullByDefault
public class AndroidTvNotificationsDisplayHandler extends BaseThingHandler {
    private final Logger logger = LoggerFactory.getLogger(getClass());
    private final HttpClient httpClient;
    private @Nullable ScheduledFuture<?> pollingFuture = null;
    private EventLoopGroup serversLoopGroup = new NioEventLoopGroup();
    private @Nullable ServerBootstrap serverBootstrap;
    private @Nullable ChannelFuture serverFuture = null;
    public String baseUrlAndPort = "";
    private String openHABipAddress = "";
    private String position = "0";
    private String fontSize = "0";

    private AndroidTvNotificationsDisplayConfiguration config = new AndroidTvNotificationsDisplayConfiguration();

    public AndroidTvNotificationsDisplayHandler(Thing thing, HttpClient httpClient) {
        super(thing);
        this.httpClient = httpClient;
    }

    private AndroidTvNotificationsDisplayHandler getHandle() {
        return this;
    }

    public String sendGetRequest(String url) {
        Request request;
        String errorReason = "";
        request = httpClient.newRequest(baseUrlAndPort + url);
        request.headers(headers -> headers.put("User-Agent", "Dalvik/2.1.0 (Linux; U; Android 13; CPH2195 Build/TP1A.220905.001)"));
        request.headers(headers -> headers.put("Host", config.address + ":" + config.port));
        request.headers(headers -> headers.put("Connection", "Keep-Alive"));
        request.headers(headers -> headers.put("Accept-Encoding", "gzip"));
        request.headers(headers -> headers.put("content-length", "0"));
        request.timeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        request.method(HttpMethod.GET);

        logger.debug("Sending TV GET:{}", url);

        try {
            ContentResponse contentResponse = request.send();
            if (contentResponse.getStatus() == 200) {
                return contentResponse.getContentAsString();
            } else {
                errorReason = String.format("TV request failed with %d: %s", contentResponse.getStatus(),
                        contentResponse.getContentAsString());
            }
        } catch (TimeoutException e) {
            errorReason = "TimeoutException: TV was not reachable on your network";
        } catch (ExecutionException e) {
            errorReason = String.format("ExecutionException: %s", e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            errorReason = String.format("InterruptedException: %s", e.getMessage());
        }
        return errorReason;
    }

    public String sendPostMultipartRequest() {
        Request request = httpClient.POST(baseUrlAndPort + "/");
        request.timeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        request.headers(headers -> headers.put("Host", "192.168.1.85:7676"));
        // request.headers(headers -> headers.put("Host", config.address + ":" + config.port));
        request.headers(headers -> headers.put("User-Agent", "python-requests/2.31.0"));
        request.headers(headers -> headers.put("Accept-Encoding", "gzip, deflate, br"));
        request.headers(headers -> headers.put("Accept", "*/*"));
        request.headers(headers -> headers.put("Connection", "keep-alive"));
        MultiPartRequestContent multiPart = new MultiPartRequestContent("9b991ded48683a4e8d7fa86bbf6cc218");
        multiPart.addPart(new MultiPart.ByteBufferPart("filename", "icon.png",
                HttpFields.build().add(HttpHeader.EXPIRES, "0"), getIconData("qualityofservice-1.png")));
        multiPart.addPart(textPart("msg", "message here"));
        multiPart.addPart(textPart("title", "title here"));
        multiPart.addPart(textPart("duration", "30"));
        multiPart.close();
        request.body(multiPart);
        String errorReason = "";
        try {
            ContentResponse contentResponse = request.send();
            if (contentResponse.getStatus() == 200) {
                logger.trace("Response back from TV:{}", contentResponse.getContentAsString());
                return contentResponse.getContentAsString();
            } else {
                errorReason = String.format("Android Notification request failed with %d: %s",
                        contentResponse.getStatus(), contentResponse.getContentAsString());
            }
        } catch (InterruptedException e) {
            errorReason = String.format("InterruptedException: %s", e.getMessage());
        } catch (TimeoutException e) {
            errorReason = "TimeoutException: TV was not reachable on your network";
        } catch (ExecutionException e) {
            errorReason = String.format("ExecutionException: %s", e.getMessage());
        }
        logger.info("Returned Error Message:{}", errorReason);
        return errorReason;
    }

    private MultiPart.Part textPart(String name, String value) {
        return new MultiPart.ContentSourcePart(name, null, HttpFields.EMPTY, new StringRequestContent(value));
    }

    private ByteBuffer getIconData(String filename) {
        String configDirectory = OpenHAB.getConfigFolder();
        File file = new File(new File(configDirectory, "icons/classic/"), filename);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            BufferedImage bi = ImageIO.read(file);
            ImageIO.write(bi, "png", out);
        } catch (IOException e) {
            logger.info("exception reading png icon file");
        }
        return ByteBuffer.wrap(out.toByteArray());
    }

    public String sendQueryRequest(String url) {
        Request request = httpClient.POST(baseUrlAndPort + url);
        request.timeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        request.headers(headers -> headers.put("Authorization", "Basic Og=="));
        request.headers(headers -> headers.put("Connection", "Keep-Alive"));
        request.headers(headers -> headers.put("Host", "192.168.1.85:7676"));
        request.headers(headers -> headers.put("User-Agent", "Dalvik/2.1.0 (Linux; U; Android 12; CPH2195 Build/SKQ1.210216.001)"));
        request.headers(headers -> headers.put("Accept-Encoding", "gzip, deflate, br"));
        request.headers(headers -> headers.put("Accept", "*/*"));
        request.headers(headers -> headers.put(HttpHeader.CONTENT_LENGTH, "0"));
        String errorReason = "";
        try {
            ContentResponse contentResponse = request.send();
            if (contentResponse.getStatus() == 200) {
                logger.trace("Response back from TV:{}", contentResponse.getContentAsString());
                return contentResponse.getContentAsString();
            } else {
                errorReason = String.format("Android Notification request failed with %d: %s",
                        contentResponse.getStatus(), contentResponse.getReason());
            }
        } catch (InterruptedException e) {
            errorReason = String.format("InterruptedException: %s", e.getMessage());
        } catch (TimeoutException e) {
            errorReason = "TimeoutException: WLED was not reachable on your network";
        } catch (ExecutionException e) {
            errorReason = String.format("ExecutionException: %s", e.getMessage());
        }
        logger.warn("TV returned error message:{}", errorReason);
        return errorReason;
    }

    public String getLocalIpAddress() {
        try {
            for (Enumeration<NetworkInterface> enumNetworks = NetworkInterface.getNetworkInterfaces(); enumNetworks
                    .hasMoreElements();) {
                NetworkInterface networkInterface = enumNetworks.nextElement();
                for (Enumeration<InetAddress> enumIpAddr = networkInterface.getInetAddresses(); enumIpAddr
                        .hasMoreElements();) {
                    InetAddress inetAddress = enumIpAddr.nextElement();
                    if (!inetAddress.isLoopbackAddress() && inetAddress.getHostAddress().toString().length() < 18
                            && inetAddress.isSiteLocalAddress()) {
                        openHABipAddress = inetAddress.getHostAddress().toString();
                        logger.debug("Possible NIC/IP match found:{}", openHABipAddress);
                    }
                }
            }
        } catch (SocketException ex) {
        }
        return openHABipAddress;
    }

    @SuppressWarnings("null")
    public void startStreamServer(boolean start) {
        getLocalIpAddress();
        if (!start) {
            serversLoopGroup.shutdownGracefully();
            serverBootstrap = null;
        } else {
            if (serverBootstrap == null) {
                try {
                    serversLoopGroup = new NioEventLoopGroup();
                    serverBootstrap = new ServerBootstrap();
                    serverBootstrap.group(serversLoopGroup);
                    serverBootstrap.channel(NioServerSocketChannel.class);
                    // IP "0.0.0.0" will bind the server to all network connections//
                    serverBootstrap.localAddress(new InetSocketAddress("0.0.0.0", 7676));
                    serverBootstrap.childHandler(new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel socketChannel) throws Exception {
                            socketChannel.pipeline().addLast("idleStateHandler", new IdleStateHandler(60, 180, 0));
                            socketChannel.pipeline().addLast("HttpServerCodec", new HttpServerCodec());
                            socketChannel.pipeline().addLast(new HttpObjectAggregator(Integer.MAX_VALUE));
                            socketChannel.pipeline().addLast("streamServerHandler",
                                    new StreamServerHandler(getHandle()));
                        }
                    });
                    serverFuture = serverBootstrap.bind().sync();
                    serverFuture.await(4000);
                    logger.info(
                            "A File server has started at openHAB's IP {}:7676 you can tell your mobile phone app that this is a TV and send messages directly to openHAB.",
                            openHABipAddress);
                } catch (Exception e) {
                    logger.error("Exception occured when starting the streaming server: {}", e.getMessage());
                }
            }
        }
    }

    @Override
    public void handleCommand(ChannelUID channelUID, Command command) {
        if (!(command instanceof RefreshType)) {
            switch (channelUID.getId()) {
                case CHANNEL_DISPLAY_NOTIFICATIONS:
                    if (command instanceof OnOffType) {
                    }
                    break;
                case CHANNEL_SEND_TEST_NOTIFICATION:
                    if (command instanceof OnOffType) {
                        sendQueryRequest("/show?title=openHAB&msg=TheTestMessageWorks&fontsize=" + fontSize
                                + "&position=" + position);
                        // sendPostMultipartRequest();
                    }
                    break;
                case CHANNEL_SEND_NOTIFICATION:
                    if (command instanceof StringType) {
                        try {
                            sendQueryRequest("/show?title=openHAB&msg=" + URLEncoder.encode(command.toString(), "UTF-8")
                                    + "&fontsize=" + fontSize + "&position=" + position);
                        } catch (UnsupportedEncodingException e) {
                            logger.warn("UnsupportedEncodingException:{}", e.getMessage());
                        }
                    }
                    break;
                case CHANNEL_FONT_SIZE:
                    if (command instanceof StringType) {
                        fontSize = command.toString();
                    }
                    break;
                case CHANNEL_DISPLAY_POSITION:
                    if (command instanceof StringType) {
                        position = command.toString();
                    }
                    break;
            }
        }
    }

    @Override
    public void initialize() {
        config = getConfigAs(AndroidTvNotificationsDisplayConfiguration.class);
        if (config.address.contains("://")) {
            logger.warn("Address needs to be a pure IP or hostname that does not include http/s");
            baseUrlAndPort = config.address + ":" + config.port;
        } else {
            baseUrlAndPort = "http://" + config.address + ":" + config.port;
        }
        startStreamServer(true);
        updateStatus(ThingStatus.ONLINE);
        pollingFuture = scheduler.scheduleWithFixedDelay(this::pollState, 0, config.pollTime, TimeUnit.SECONDS);
    }

    @Override
    public void dispose() {
        startStreamServer(false);
        Future<?> future = pollingFuture;
        if (future != null) {
            future.cancel(true);
            pollingFuture = null;
        }
    }

    private void pollState() {
        String result = sendGetRequest("/available");
        if (result.startsWith("OK")) {
            updateStatus(ThingStatus.ONLINE);
        } else {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.COMMUNICATION_ERROR, result);
        }
    }

    @Override
    public Collection<Class<? extends ThingHandlerService>> getServices() {
        return Collections.singleton(AndroidNotificationActions.class);
    }

    public boolean sendText(String messageID, @Nullable String title, @Nullable String message,
            @Nullable String largeIcon, @Nullable String smallIcon, @Nullable String smallIconColor,
            @Nullable String corner, @Nullable Integer duration) {
        try {
            return "OK".equals(sendQueryRequest("/show?title=" + URLEncoder.encode(title, "UTF-8").replace("+", "%20")
                    + "&msg=" + URLEncoder.encode(message, "UTF-8").replace("+", "%20") + "&fontsize=" + fontSize
                    + "&position=" + position));
        } catch (UnsupportedEncodingException e) {
            logger.warn("UnsupportedEncodingException:{}", e.getMessage());
        }
        return false;
    }

    public boolean sendVideo(String messageID, @Nullable String title, @Nullable String message, String videoURL,
            @Nullable String largeIcon, @Nullable String smallIcon, @Nullable String smallIconColor,
            @Nullable String corner, @Nullable Integer duration) {
        try {
            return "OK".equals(sendQueryRequest("/show?title=openHAB&msg="
                    + URLEncoder.encode("Video is NOT implemented yet", "UTF-8").replace("+", "%20") + "&fontsize="
                    + fontSize + "&position=" + position));
        } catch (UnsupportedEncodingException e) {
            logger.warn("UnsupportedEncodingException:{}", e.getMessage());
        }
        return false;
    }

    public boolean sendImage(String messageID, @Nullable String title, @Nullable String message, String imageURL,
            @Nullable String largeIcon, @Nullable String smallIcon, @Nullable String smallIconColor,
            @Nullable String corner, @Nullable Integer duration) {
        try {
            return "OK".equals(sendQueryRequest("/show?title=openHAB&msg="
                    + URLEncoder.encode("Image is NOT implemented yet", "UTF-8").replace("+", "%20") + "&fontsize="
                    + fontSize + "&position=" + position));
        } catch (UnsupportedEncodingException e) {
            logger.warn("UnsupportedEncodingException:{}", e.getMessage());
        }
        return false;
    }

    public boolean sendFixedNotification(String messageID, @Nullable String messageColor, @Nullable String message,
            @Nullable String icon, @Nullable String iconColor, @Nullable String borderColor,
            @Nullable String backgroundColor, @Nullable Integer expiration, @Nullable String shape,
            @Nullable Boolean visible) {
        try {
            return "OK".equals(sendQueryRequest("/show?title=openHAB&msg="
                    + URLEncoder.encode("Fix Notifications are only in TvOverlay", "UTF-8").replace("+", "%20")
                    + "&fontsize=" + fontSize + "&position=" + position));
        } catch (UnsupportedEncodingException e) {
            logger.warn("UnsupportedEncodingException:{}", e.getMessage());
        }
        return false;
    }
}
