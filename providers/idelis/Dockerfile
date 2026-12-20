FROM rust:1.100.1 AS build
WORKDIR /idelis-processor
COPY providers/idelis/Cargo.toml providers/idelis/Cargo.lock ./
COPY providers/idelis/src/ ./src/
RUN cargo build --release --locked

FROM debian:13.8-slim
RUN apt-get update \
	&& apt-get install --yes --no-install-recommends ca-certificates tzdata \
	&& rm -rf /var/lib/apt/lists/*
COPY --from=build /idelis-processor/target/release/idelis-processor /usr/local/bin/idelis-processor
ENTRYPOINT ["idelis-processor"]
