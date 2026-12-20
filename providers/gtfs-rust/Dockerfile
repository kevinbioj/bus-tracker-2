FROM rust:1.100-slim-bookworm AS build
WORKDIR /gtfs-processor
COPY Cargo.toml Cargo.lock ./
COPY src/ ./src/
RUN cargo build --release --locked

FROM debian:bookworm-slim
RUN apt-get update \
	&& apt-get install --yes --no-install-recommends ca-certificates tzdata \
	&& rm -rf /var/lib/apt/lists/*
COPY --from=build /gtfs-processor/target/release/gtfs-processor /usr/local/bin/gtfs-processor
ENTRYPOINT ["gtfs-processor"]
