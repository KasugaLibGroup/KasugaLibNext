FROM docker.1ms.run/eclipse-temurin:21-jdk-noble

ARG http_proxy
ARG https_proxy

ENV DEBIAN_FRONTEND=noninteractive

RUN apt-get update \
    && apt-get install --no-install-recommends -y \
        bash \
        build-essential \
        ca-certificates \
        cmake \
        git \
        libgl1-mesa-dev \
        libgl1-mesa-dri \
        libglx-mesa0 \
        libxcursor-dev \
        libxext-dev \
        libxfixes-dev \
        libxi-dev \
        libxinerama-dev \
        libxkbcommon-dev \
        libxrandr-dev \
        libxrender-dev \
        libxxf86vm-dev \
        mesa-utils \
        ninja-build \
        pkg-config \
        xauth \
        xvfb \
    && rm -rf /var/lib/apt/lists/*
