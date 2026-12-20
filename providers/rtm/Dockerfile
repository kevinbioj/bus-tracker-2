FROM rust:1.100.1 AS build
WORKDIR /rtm-processor
COPY providers/rtm/Cargo.toml providers/rtm/Cargo.lock ./
COPY providers/rtm/src/ ./src/
RUN cargo build --release --locked

FROM debian:13.8-slim
RUN apt-get update \
	&& apt-get install --yes --no-install-recommends ca-certificates tzdata \
	&& rm -rf /var/lib/apt/lists/*
COPY --from=build /rtm-processor/target/release/rtm-processor /usr/local/bin/rtm-processor
ENTRYPOINT ["rtm-processor"]
