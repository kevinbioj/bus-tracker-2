FROM rust:1.100.1 AS build
WORKDIR /gtfs-processor
COPY providers/gtfs/Cargo.toml providers/gtfs/Cargo.lock ./
COPY providers/gtfs/src/ ./src/
RUN cargo build --release --locked

FROM debian:13.8-slim
RUN apt-get update \
	&& apt-get install --yes --no-install-recommends ca-certificates tzdata \
	&& rm -rf /var/lib/apt/lists/*
COPY --from=build /gtfs-processor/target/release/gtfs-processor /usr/local/bin/gtfs-processor
ENTRYPOINT ["gtfs-processor"]
