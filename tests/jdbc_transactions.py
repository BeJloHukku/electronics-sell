"""Проверка CLI на отдельной временной БД. Запуск после gradlew installDist."""
import os
import subprocess
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CLI = ROOT / "src/java/build/install/electronics-orders/bin/electronics-orders"
DB = "orders_test_" + uuid.uuid4().hex
PSQL = ["psql", "-XwqAt", "-v", "ON_ERROR_STOP=1", "-d", DB]
ENV = dict(os.environ, PGDATABASE=DB, PGUSER="electronics_app")
ENV.pop("PGPASSWORD", None)
if "APP_PGPASSFILE" in ENV:
    ENV["PGPASSFILE"] = ENV["APP_PGPASSFILE"]


def sql(command):
    return subprocess.check_output(PSQL + ["-c", command], text=True, timeout=15).strip()


def cli(*args, failure=False):
    run = subprocess.run([CLI, *args], env=ENV, text=True, capture_output=True, timeout=20)
    if run.returncode != (1 if failure else 0):
        raise AssertionError(run.stderr or run.stdout)
    return run.stderr if failure else run.stdout


AT = "2026-11-01T12:00:00+03:00"


def process(number, failure=False, at=AT):
    return cli("--request-id", str(number), "--at", at, failure=failure)


def snapshot():
    return [sql(f"SELECT to_jsonb(t) FROM {table} t ORDER BY 1") for table in
            ("requests", "orders", "order_items", "stocks", "reservations", "check_results")]


def concurrent(first, second, product):
    # Удерживаем строку до момента, когда обе JVM действительно ждут блокировку.
    with subprocess.Popen(PSQL, stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True) as guard:
        guard.stdin.write(f"BEGIN; SELECT product_id FROM stocks WHERE product_id={product} FOR UPDATE;\n")
        guard.stdin.flush()
        assert guard.stdout.readline().strip() == str(product)
        with ThreadPoolExecutor(max_workers=2) as pool:
            jobs = [pool.submit(process, number) for number in (first, second)]
            try:
                deadline = time.monotonic() + 12
                while sql("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() "
                          "AND usename='electronics_app' AND wait_event_type='Lock'") != "2":
                    for job in jobs:
                        if job.done():
                            raise AssertionError(job.result())
                    if time.monotonic() > deadline:
                        raise AssertionError("Нет двух ожидающих транзакций")
                    time.sleep(0.1)
            finally:
                guard.communicate("ROLLBACK;\n", timeout=5)
            return [job.result() for job in jobs]


def state(ids):
    return subprocess.check_output(PSQL + ["-v", f"ids={ids}", "-f", ROOT / "tests/state.sql"],
                                   text=True, timeout=15).strip()


def start(case, ids):
    print(f"\n{case}\nДо SQL\n{state(ids)}")


def finish(ids, *outputs):
    print("CLI", *(out.strip() for out in outputs), "После SQL", state(ids), sep="\n")


def check(case, number, expected, message, at=AT):
    start(case, number)
    output = process(number, at=at)
    finish(number, output)
    actual = state(number)
    assert actual == f"{number}|{expected}", actual
    assert message in output and output == cli("--show", str(number)), output
    assert ("Сумма:" in output) == expected.startswith("confirmed|")


def operations():
    assert "105: new" in cli("--list")
    check("T01", 106, "needs_clarification|||||request_data-|2,3,1,2",
          " ".join(f"Не заполнено поле {key}." for key in
                   ("delivery_address_id", "country", "city", "street", "house")))
    check("T02", 107, "needs_clarification|||||request_data-|2,3,1,2", "Состав заявки пуст.")
    check("T03", 111, "needs_clarification|||||request_data-|2,3,1,2",
          "Позиция 1: нужен product_id и целое количество больше нуля.")
    check("T04", 108, "rejected|4|rejected|1*2@-/0,1*1@-/0||request_data+,stock-,stock-|2,3,1,2",
          "требуется 3, доступно 2")
    check("T05", 110, "awaiting_price|5|awaiting_price|4*1@-/0||request_data+,stock+,reservation-|2,3,1,2",
          "нет единственной действующей цены")
    sql("INSERT INTO prices(product_id, price_value, valid_from) VALUES (4,150000,'2026-11-01T09:00Z')")
    check("T06", 110, "confirmed|5|confirmed|4*1@150000/1|150000|request_data+,stock+,reservation-,"
          "request_data+,stock+,reservation+|2,3,1,1", "1 500,00 руб.")
    check("T07", 109, "confirmed|6|confirmed|2*3@749000/3|2247000|request_data+,stock+,reservation+|2,0,1,1",
          "22 470,00 руб.")


def prices():
    query = "SELECT product_id,price_value FROM prices WHERE product_id=1 ORDER BY valid_from"
    before = sql(query)
    insert = "INSERT INTO prices(product_id,price_value,valid_from) VALUES (1,1,'2026-10-01T00:00Z')"
    run = subprocess.run(PSQL + ["-v", "VERBOSITY=verbose", "-c", insert],
                         capture_output=True, text=True, timeout=15)
    print("\nT08\nДо SQL", before, run.stderr.splitlines()[0], "После SQL", sql(query), sep="\n")
    assert run.returncode != 0 and "23P01" in run.stderr and before == sql(query)

    sql("INSERT INTO requests(request_id,client_id,received_at,delivery_address_id) "
        "VALUES (112,1,'2026-09-30T20:59Z',1),(113,1,'2026-09-30T20:59Z',1); "
        "INSERT INTO request_items(request_id,product_id,quantity) VALUES (112,1,1),(113,1,1)")
    check("T09", 112, "confirmed|4|confirmed|1*1@5299000/1|5299000|request_data+,stock+,reservation+|1,3,1,2",
          "52 990,00 руб.", "2026-09-30T20:59:59.999999Z")
    check("T10", 113, "confirmed|5|confirmed|1*1@4999000/1|4999000|request_data+,stock+,reservation+|0,3,1,2",
          "49 990,00 руб.", "2026-09-30T21:00:00Z")


def transactions():
    before = snapshot()
    sql("ALTER TABLE check_results ADD CONSTRAINT test_failure CHECK (request_id <> 105)")
    start("T11", 105)
    error = process(105, failure=True)
    finish(105, error.splitlines()[0])
    assert "23514" in error and "test_failure" in error and before == snapshot()
    sql("ALTER TABLE check_results DROP CONSTRAINT test_failure")

    start("T12", 105)
    first, second = concurrent(105, 105, 1)
    finish(105, first, second)
    assert first == second == cli("--show", "105") and "64 970,00" in first
    assert state(105) == ("105|confirmed|5|confirmed|1*1@4999000/1,2*2@749000/2|6497000|"
                          "request_data+,stock+,stock+,reservation+,reservation+|1,1,1,2")
    assert sql("SELECT count(*) FROM check_results") == "18"
    after = snapshot()
    start("T13", 105)
    repeat = process(105)
    finish(105, repeat)
    assert repeat == first and after == snapshot()

    sql("INSERT INTO requests(request_id,client_id,received_at,delivery_address_id) "
        "VALUES (112,1,'2026-11-01T08:59Z',1),(113,1,'2026-11-01T08:59Z',1); "
        "INSERT INTO request_items(request_id,product_id,quantity) VALUES (112,2,1),(113,2,1)")
    start("T14", "112,113")
    results = concurrent(112, 113, 2)
    finish("112,113", *results)
    assert sum("Статус: Подтвержден" in result for result in results) == 1
    assert sum("Статус: Отклонен" in result for result in results) == 1
    assert sorted(row.split("|", 3)[3] for row in state("112,113").splitlines()) == [
        "confirmed|2*1@749000/1|749000|request_data+,stock+,reservation+|1,0,1,2",
        "rejected|2*1@-/0||request_data+,stock-|1,0,1,2"]
    for number, result in zip((112, 113), results):
        assert result == cli("--show", str(number))


def run_group(test):
    subprocess.run(["createdb", DB], check=True)
    try:
        for script in ("schema.sql", "seed.sql", "grants.sql"):
            subprocess.run(PSQL + ["-f", ROOT / "db" / script], check=True)
        test()
    finally:
        subprocess.run(["dropdb", DB], check=True)


if __name__ == "__main__":
    if not __debug__:
        raise RuntimeError("Запустите Python без -O для проверки assert")
    for group in (operations, prices, transactions):
        run_group(group)
    print("\nПройдены T01–T14.")
