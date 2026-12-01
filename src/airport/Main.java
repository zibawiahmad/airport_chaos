package airport;

/**
 * Entry point.
 *   java -cp out airport.Main                      interactive numbered menu
 *   java -cp out airport.Main --batch <file>       run a command file (batch mode)
 *   java -cp out airport.Main --test               run the automated test suite
 *   java -cp out airport.Main --bench [which]      run benchmarks
 *   java -cp out airport.Main <COMMAND ...>        run one command, e.g.  PERFECT_HASH
 */
public class Main {
    public static void main(String[] args) throws Exception {
        AirportSystem sys = new AirportSystem();
        CommandRunner runner = new CommandRunner(sys);
        if (args.length == 0) {
            runner.interactiveLoop();
        } else if (args[0].equals("--batch") || args[0].equals("-b")) {
            if (args.length < 2) { System.out.println("usage: --batch <command-file>"); System.exit(2); }
            for (int i = 1; i < args.length; i++) runner.runFile(args[i]);
        } else if (args[0].equals("--test")) {
            System.exit(Tests.runAll() ? 0 : 1);
        } else if (args[0].equals("--bench")) {
            Benchmark.runAll(args.length > 1 ? args[1] : "ALL");
        } else {
            StringBuilder sb = new StringBuilder();
            for (String s : args) sb.append(s.contains(" ") ? "\"" + s + "\"" : s).append(' ');
            runner.execute(sb.toString());
        }
    }
}
