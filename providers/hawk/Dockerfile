FROM rust:1.100.1 AS build
WORKDIR /hawk-processor
COPY providers/hawk/Cargo.toml providers/hawk/Cargo.lock ./
COPY providers/hawk/src/ ./src/
RUN cargo build --release --locked

FROM debian:13.8-slim
RUN apt-get update \
	&& apt-get install --yes --no-install-recommends ca-certificates tzdata \
	&& rm -rf /var/lib/apt/lists/*
COPY --from=build /hawk-processor/target/release/hawk-processor /usr/local/bin/hawk-processor
# NETWORK_REF, HAWK_ID, INFO_TOKEN and OPERATOR_REF are read from the environment.
ENTRYPOINT ["hawk-processor"]
