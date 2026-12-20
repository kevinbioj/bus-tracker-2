FROM rust:1.100.1 AS build
WORKDIR /flowly-processor
COPY providers/flowly/Cargo.toml providers/flowly/Cargo.lock ./
COPY providers/flowly/src/ ./src/
RUN cargo build --release --locked

FROM debian:13.8-slim
RUN apt-get update \
	&& apt-get install --yes --no-install-recommends ca-certificates tzdata \
	&& rm -rf /var/lib/apt/lists/*
COPY --from=build /flowly-processor/target/release/flowly-processor /usr/local/bin/flowly-processor
ENTRYPOINT ["flowly-processor"]
