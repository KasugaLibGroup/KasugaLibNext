#!/usr/bin/env bash
set -euo pipefail

if (($# == 0)); then
    echo "Usage: bash scripts/run-gradle-ci-docker.sh <gradle-arguments...>" >&2
    exit 2
fi

repository_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
workspace="${GITHUB_WORKSPACE:-$repository_root}"
home_dir="${HOME:-$(getent passwd "$(id -u)" | cut -d: -f6)}"
if [[ -z "$home_dir" ]]; then
    echo "Could not determine a home directory for the Gradle cache." >&2
    exit 1
fi
gradle_cache="${LATTICE_CI_GRADLE_CACHE:-$home_dir/.cache/lattice-gradle-ci}"
docker_image="lattice-gradle-ci:local"
docker_command=(docker)
docker_build_args=()
docker_run_env=()
if [[ "${LATTICE_CI_DOCKER_SUDO:-false}" == "true" ]]; then
    docker_command=(sudo -n docker)
fi
if [[ -n "${LATTICE_CI_DOCKER_PROXY:-}" ]]; then
    docker_build_args+=(--build-arg "http_proxy=$LATTICE_CI_DOCKER_PROXY")
    docker_build_args+=(--build-arg "https_proxy=$LATTICE_CI_DOCKER_PROXY")
    docker_run_env+=(--env "HTTP_PROXY=$LATTICE_CI_DOCKER_PROXY")
    docker_run_env+=(--env "HTTPS_PROXY=$LATTICE_CI_DOCKER_PROXY")
    docker_run_env+=(--env "http_proxy=$LATTICE_CI_DOCKER_PROXY")
    docker_run_env+=(--env "https_proxy=$LATTICE_CI_DOCKER_PROXY")
fi

if ! command -v "${docker_command[0]}" >/dev/null 2>&1; then
    echo "Docker is required to run the CI Gradle checks." >&2
    exit 127
fi

mkdir -p "$gradle_cache"
"${docker_command[@]}" build \
    --pull \
    "${docker_build_args[@]}" \
    --file "$repository_root/ci/docker/gradle-ci.Dockerfile" \
    --tag "$docker_image" \
    "$repository_root/ci/docker"

docker_run_options=(run --rm --user "$(id -u):$(id -g)" --shm-size=1g)
if [[ -n "${LATTICE_CI_DOCKER_CPUS:-}" ]]; then
    docker_run_options+=(--cpus "$LATTICE_CI_DOCKER_CPUS")
fi
if [[ -n "${LATTICE_CI_DOCKER_MEMORY:-}" ]]; then
    docker_run_options+=(--memory "$LATTICE_CI_DOCKER_MEMORY")
fi

"${docker_command[@]}" "${docker_run_options[@]}" \
    "${docker_run_env[@]}" \
    --env HOME=/tmp \
    --env GRADLE_USER_HOME=/gradle-cache \
    --env "GRADLE_OPTS=${GRADLE_OPTS:-}" \
    --env "JAVA_TOOL_OPTIONS=${JAVA_TOOL_OPTIONS:-}" \
    --env "LIBGL_ALWAYS_SOFTWARE=${LIBGL_ALWAYS_SOFTWARE:-1}" \
    --env "LATTICE_CI_USE_XVFB=${LATTICE_CI_USE_XVFB:-false}" \
    --volume "$workspace:/workspace" \
    --volume "$gradle_cache:/gradle-cache" \
    --workdir /workspace \
    "$docker_image" \
    bash -euo pipefail -c '
        installed_gradle_version="$(gradle --version --console=plain | sed -n "s/^Gradle //p" | head -n 1)"
        if [[ "$installed_gradle_version" != "$LATTICE_CI_GRADLE_VERSION" ]]; then
            echo "Docker image Gradle version $installed_gradle_version does not match $LATTICE_CI_GRADLE_VERSION." >&2
            exit 1
        fi
        if [[ "$LATTICE_CI_USE_XVFB" == "true" ]]; then
            exec xvfb-run -a gradle "$@"
        fi
        exec gradle "$@"
    ' -- "$@"
