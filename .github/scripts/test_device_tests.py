import unittest

from check_device_tests import check_results


def run_log(count):
    rows = []
    for number in range(1, count + 1):
        for code in (1, 0):
            rows.extend([
                "INSTRUMENTATION_STATUS: class=ExampleTest",
                f"INSTRUMENTATION_STATUS: current={number}",
                f"INSTRUMENTATION_STATUS: numtests={count}",
                f"INSTRUMENTATION_STATUS: test=example{number}",
                f"INSTRUMENTATION_STATUS_CODE: {code}",
            ])
    rows.extend(["INSTRUMENTATION_RESULT: stream=", "", "Time: 1", "",
                 f"OK ({count} {'test' if count == 1 else 'tests'})", "", "INSTRUMENTATION_CODE: -1"])
    return "\n".join(rows)


class DeviceResultsTest(unittest.TestCase):
    def test_complete_run(self):
        self.assertEqual(check_results(run_log(1)), 1)
        self.assertEqual(check_results(run_log(2).replace("\n", "\r\n")), 2)

    def test_failure_error_skips_and_assumptions(self):
        for code in (-1, -2, -3, -4):
            with self.subTest(code=code), self.assertRaises(ValueError):
                check_results(run_log(2).replace("CODE: 0", f"CODE: {code}", 1))

    def test_crash_empty_and_truncated_output(self):
        for log in ("", run_log(0), run_log(2).split("OK")[0],
                    run_log(2).replace("CODE: -1", "CODE: 0"),
                    "INSTRUMENTATION_CODE: 0\n" + run_log(2),
                    "INSTRUMENTATION_RESULT: shortMsg=Process crashed.\n" + run_log(2)):
            with self.subTest(log=log), self.assertRaises(ValueError):
                check_results(log)

    def test_mismatched_counts_and_missing_or_duplicate_tests(self):
        for old, new in (("numtests=2", "numtests=3"), ("OK (2 tests)", "OK (1 test)"),
                         ("current=2", "current=1"), ("CODE: 0", "CODE: 1")):
            with self.subTest(old=old), self.assertRaises(ValueError):
                check_results(run_log(2).replace(old, new))


if __name__ == "__main__":
    unittest.main()
