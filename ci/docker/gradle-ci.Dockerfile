ARG GRADLE_VERSION=8.14.3
FROM docker.1ms.run/gradle:${GRADLE_VERSION}-jdk21

ARG GRADLE_VERSION
USER root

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

ENV LATTICE_CI_GRADLE_VERSION=${GRADLE_VERSION}
