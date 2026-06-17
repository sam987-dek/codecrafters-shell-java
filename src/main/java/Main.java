import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class Main {

    private static class Job {
        final int jobNumber;
        final long processId;
        final Process process;
        final String command;

        Job(int jobNumber, long processId, Process process, String command) {
            this.jobNumber = jobNumber;
            this.processId = processId;
            this.process = process;
            this.command = command;
        }
    }

    private static final List<Job> backgroundJobs = new ArrayList<>();

    private static String getJobMarker(int jobIndex, int jobCount) {
        if (jobIndex == jobCount - 1) {
            return "+";
        }
        if (jobIndex == jobCount - 2) {
            return "-";
        }
        return " ";
    }

    private static int nextJobNumber() {
        int jobNumber = 1;
        while (true) {
            boolean jobNumberInUse = false;
            for (Job job : backgroundJobs) {
                if (job.jobNumber == jobNumber) {
                    jobNumberInUse = true;
                    break;
                }
            }
            if (!jobNumberInUse) {
                return jobNumber;
            }
            jobNumber++;
        }
    }

    private static class ParsedCommand {
        final List<String> arguments;
        final List<Boolean> tokenHasSyntaxFlags;

        ParsedCommand(List<String> arguments, List<Boolean> tokenHasSyntaxFlags) {
            this.arguments = arguments;
            this.tokenHasSyntaxFlags = tokenHasSyntaxFlags;
        }
    }

    private static class CommandWithRedirect {
        final List<String> arguments;
        final List<Boolean> tokenHasSyntaxFlags;
        final String stdoutRedirectTarget;
        final boolean stdoutAppend;
        final String stderrRedirectTarget;
        final boolean stderrAppend;

        CommandWithRedirect(List<String> arguments, List<Boolean> tokenHasSyntaxFlags, String stdoutRedirectTarget,
                boolean stdoutAppend, String stderrRedirectTarget, boolean stderrAppend) {
            this.arguments = arguments;
            this.tokenHasSyntaxFlags = tokenHasSyntaxFlags;
            this.stdoutRedirectTarget = stdoutRedirectTarget;
            this.stdoutAppend = stdoutAppend;
            this.stderrRedirectTarget = stderrRedirectTarget;
            this.stderrAppend = stderrAppend;
        }
    }

    private static File findExecutable(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) {
            return null;
        }
        String[] directories = pathEnv.split(File.pathSeparator);
        for (String dir : directories) {
            File file = new File(dir, command);
            if (file.exists() && file.isFile() && file.canExecute()) {
                return file;
            }
        }
        return null;
    }

    private static File findExecutableWithPrefix(String prefix) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) return null;
        String[] directories = pathEnv.split(File.pathSeparator);
        for (String dir : directories) {
            File d = new File(dir);
            if (!d.isDirectory()) continue;
            File[] files = d.listFiles();
            if (files == null) continue;
            for (File file : files) {
                if (file.getName().startsWith(prefix) && file.isFile() && file.canExecute()) {
                    return file;
                }
            }
        }
        return null;
    }

    private static boolean isBuiltIn(String command) {
        return command.equals("echo")
                || command.equals("exit")
                || command.equals("type")
                || command.equals("pwd")
                || command.equals("cd")
                || command.equals("jobs");
    }

    private static ParsedCommand parseCommand(String input) {
        List<String> arguments = new ArrayList<>();
        List<Boolean> tokenHasSyntaxFlags = new ArrayList<>();
        StringBuilder currentArgument = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        boolean escaping = false;
        boolean argumentStarted = false;
        boolean currentTokenHasSyntax = false;

        for (int index = 0; index < input.length(); index++) {
            char currentCharacter = input.charAt(index);

            if (escaping) {
                currentArgument.append(currentCharacter);
                argumentStarted = true;
                currentTokenHasSyntax = true;
                escaping = false;
            } else if (inSingleQuotes) {
                if (currentCharacter == '\'') {
                    inSingleQuotes = false;
                } else {
                    currentArgument.append(currentCharacter);
                }
            } else if (inDoubleQuotes) {
                if (currentCharacter == '\\') {
                    if (index + 1 < input.length()) {
                        char nextCharacter = input.charAt(index + 1);
                        if (nextCharacter == '"' || nextCharacter == '\\') {
                            currentArgument.append(nextCharacter);
                            argumentStarted = true;
                            currentTokenHasSyntax = true;
                            index++;
                        } else {
                            currentArgument.append('\\');
                            argumentStarted = true;
                            currentTokenHasSyntax = true;
                        }
                    } else {
                        currentArgument.append('\\');
                        argumentStarted = true;
                        currentTokenHasSyntax = true;
                    }
                } else if (currentCharacter == '"') {
                    inDoubleQuotes = false;
                } else {
                    currentArgument.append(currentCharacter);
                }
            } else if (currentCharacter == '\'') {
                inSingleQuotes = true;
                argumentStarted = true;
                currentTokenHasSyntax = true;
            } else if (currentCharacter == '"') {
                inDoubleQuotes = true;
                argumentStarted = true;
                currentTokenHasSyntax = true;
            } else if (currentCharacter == '\\') {
                escaping = true;
                currentTokenHasSyntax = true;
            } else if (currentCharacter == ' ' || currentCharacter == '\t') {
                if (argumentStarted) {
                    arguments.add(currentArgument.toString());
                    tokenHasSyntaxFlags.add(currentTokenHasSyntax);
                    currentArgument.setLength(0);
                    argumentStarted = false;
                    currentTokenHasSyntax = false;
                }
            } else {
                currentArgument.append(currentCharacter);
                argumentStarted = true;
            }
        }

        if (escaping) {
            currentArgument.append('\\');
            argumentStarted = true;
            currentTokenHasSyntax = true;
        }

        if (argumentStarted) {
            arguments.add(currentArgument.toString());
            tokenHasSyntaxFlags.add(currentTokenHasSyntax);
        }

        return new ParsedCommand(arguments, tokenHasSyntaxFlags);
    }

    private static CommandWithRedirect parseRedirect(ParsedCommand parsedCommand) {
        List<String> arguments = new ArrayList<>();
        List<Boolean> tokenHasSyntaxFlags = new ArrayList<>();
        String stdoutRedirectTarget = null;
        boolean stdoutAppend = false;
        String stderrRedirectTarget = null;
        boolean stderrAppend = false;

        for (int index = 0; index < parsedCommand.arguments.size(); index++) {
            String argument = parsedCommand.arguments.get(index);
            boolean hadSyntax = parsedCommand.tokenHasSyntaxFlags.get(index);

            if (!hadSyntax && (argument.equals(">") || argument.equals(">>") || argument.equals("1>")
                    || argument.equals("1>>") || argument.equals("2>") || argument.equals("2>>"))) {
                if (index + 1 < parsedCommand.arguments.size()) {
                    if (argument.equals("2>") || argument.equals("2>>")) {
                        stderrRedirectTarget = parsedCommand.arguments.get(index + 1);
                        stderrAppend = argument.equals("2>>");
                    } else {
                        stdoutRedirectTarget = parsedCommand.arguments.get(index + 1);
                        stdoutAppend = argument.equals(">>") || argument.equals("1>>");
                    }
                    index++;
                }
                continue;
            }

            arguments.add(argument);
            tokenHasSyntaxFlags.add(hadSyntax);
        }

        return new CommandWithRedirect(arguments, tokenHasSyntaxFlags, stdoutRedirectTarget, stdoutAppend,
                stderrRedirectTarget, stderrAppend);
    }

    private static PrintStream openRedirectStream(String redirectTarget, boolean append) throws Exception {
        return new PrintStream(new FileOutputStream(redirectTarget, append));
    }

    private static void reapCompletedJobs(PrintStream outputStream) throws Exception {
        List<Job> completedJobs = new ArrayList<>();

        for (Job job : backgroundJobs) {
            if (job.process.waitFor(0, TimeUnit.SECONDS)) {
                completedJobs.add(job);
            }
        }

        if (!completedJobs.isEmpty()) {
            backgroundJobs.removeAll(completedJobs);
            for (int i = 0; i < completedJobs.size(); i++) {
                Job job = completedJobs.get(i);
                // Last completed job gets +, others get space
                String jobMarker = (i == completedJobs.size() - 1) ? "+" : " ";
                outputStream.println(String.format("[%d]%s  %-24s %s", job.jobNumber, jobMarker, "Done", job.command));
            }
        }
    }

    private static int findPipeIndex(List<String> commandArguments, List<Boolean> tokenHasSyntaxFlags) {
        for (int index = 0; index < commandArguments.size(); index++) {
            if (commandArguments.get(index).equals("|") && !tokenHasSyntaxFlags.get(index)) {
                return index;
            }
        }
        return -1;
    }

    private static List<List<String>> splitPipeline(List<String> commandArguments, List<Boolean> tokenHasSyntaxFlags) {
        List<List<String>> stages = new ArrayList<>();
        List<String> currentStage = new ArrayList<>();

        for (int index = 0; index < commandArguments.size(); index++) {
            String arg = commandArguments.get(index);
            boolean hadSyntax = tokenHasSyntaxFlags.get(index);

            if (arg.equals("|") && !hadSyntax) {
                if (!currentStage.isEmpty()) {
                    stages.add(new ArrayList<>(currentStage));
                    currentStage.clear();
                }
            } else {
                currentStage.add(arg);
            }
        }

        if (!currentStage.isEmpty()) {
            stages.add(currentStage);
        }

        return stages;
    }

    private static void executeBuiltIn(String command, List<String> args, PrintStream outputStream,
            PrintStream errorStream, File currentDirectory) throws Exception {
        if (command.equals("echo")) {
            if (args.size() > 1) {
                outputStream.println(String.join(" ", args.subList(1, args.size())));
            } else {
                outputStream.println();
            }
        } else if (command.equals("type")) {
            String target = args.size() > 1 ? args.get(1) : "";
            if (isBuiltIn(target)) {
                outputStream.println(target + " is a shell builtin");
            } else {
                File executable = findExecutable(target);
                if (executable != null) {
                    outputStream.println(target + " is " + executable.getAbsolutePath());
                } else {
                    outputStream.println(target + ": not found");
                }
            }
        } else if (command.equals("pwd")) {
            outputStream.println(currentDirectory.getAbsolutePath());
        } else if (command.equals("jobs")) {
            // List all background jobs and reap completed ones
            List<Job> snapshot = new ArrayList<>(backgroundJobs);
            List<Job> toReap = new ArrayList<>();
            for (int jobIndex = 0; jobIndex < snapshot.size(); jobIndex++) {
                Job job = snapshot.get(jobIndex);
                String jobMarker = getJobMarker(jobIndex, snapshot.size());
                boolean running = job.process.isAlive();
                String status = running ? "Running" : "Done";
                outputStream.println(String.format("[%d]%s  %-24s %s", job.jobNumber, jobMarker, status, job.command));
                if (!running) {
                    toReap.add(job);
                }
            }
            backgroundJobs.removeAll(toReap);
        }
    }

    private static void executeMultiStagePipeline(List<List<String>> stages, PrintStream outputStream,
            PrintStream errorStream, File currentDirectory) throws Exception {
        if (stages.isEmpty()) {
            return;
        }

        List<Boolean> isBuiltInStage = new ArrayList<>();
        for (List<String> stage : stages) {
            isBuiltInStage.add(!stage.isEmpty() && isBuiltIn(stage.get(0)));
        }

        for (int i = 0; i < stages.size(); i++) {
            if (!isBuiltInStage.get(i)) {
                List<String> stage = stages.get(i);
                if (!stage.isEmpty() && findExecutable(stage.get(0)) == null) {
                    return;
                }
            }
        }

        boolean allExternal = true;
        for (Boolean isBuiltIn : isBuiltInStage) {
            if (isBuiltIn) {
                allExternal = false;
                break;
            }
        }

        if (allExternal) {
            List<ProcessBuilder> builders = new ArrayList<>();
            for (List<String> stage : stages) {
                ProcessBuilder pb = new ProcessBuilder(stage);
                pb.directory(currentDirectory);
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                builders.add(pb);
            }
            ProcessBuilder lastBuilder = builders.get(builders.size() - 1);
            lastBuilder.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            List<Process> processes = ProcessBuilder.startPipeline(builders);
            for (Process process : processes) {
                process.waitFor();
            }
            return;
        }

        List<Process> processes = new ArrayList<>();
        String currentInput = null;

        for (int stageIndex = 0; stageIndex < stages.size(); stageIndex++) {
            List<String> stage = new ArrayList<>(stages.get(stageIndex));
            String stageName = stage.get(0);
            boolean isLastStage = (stageIndex == stages.size() - 1);
            boolean isFirstStage = (stageIndex == 0);

            if (isBuiltInStage.get(stageIndex)) {
                if (isFirstStage) {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    PrintStream captureStream = new PrintStream(baos);
                    executeBuiltIn(stageName, stage, captureStream, errorStream, currentDirectory);
                    currentInput = baos.toString();
                } else if (isLastStage) {
                    if (currentInput != null && !currentInput.isEmpty()) {
                        stage.addAll(Arrays.asList(currentInput.split("\n")));
                        executeBuiltIn(stageName, stage, outputStream, errorStream, currentDirectory);
                    } else {
                        executeBuiltIn(stageName, stage, outputStream, errorStream, currentDirectory);
                    }
                } else {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    PrintStream captureStream = new PrintStream(baos);
                    if (currentInput != null && !currentInput.isEmpty()) {
                        stage.addAll(Arrays.asList(currentInput.split("\n")));
                    }
                    executeBuiltIn(stageName, stage, captureStream, errorStream, currentDirectory);
                    currentInput = baos.toString();
                }
            } else {
                ProcessBuilder pb = new ProcessBuilder(stage);
                pb.directory(currentDirectory);
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);

                if (isFirstStage) {
                    pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                } else if (currentInput != null) {
                    pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                }

                if (isLastStage) {
                    pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                } else {
                    pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                }

                Process process = pb.start();
                processes.add(process);

                if (!isFirstStage && currentInput != null) {
                    PrintStream processInput = new PrintStream(process.getOutputStream());
                    processInput.print(currentInput);
                    processInput.close();
                }

                if (!isLastStage) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
                    StringBuilder output = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        output.append(line).append("\n");
                    }
                    currentInput = output.toString();
                }
            }
        }

        for (Process process : processes) {
            process.waitFor();
        }
    }

    private static void setRawMode(boolean raw) {
        try {
            if (raw) {
                new ProcessBuilder("stty", "-icanon", "-echo", "min", "1", "time", "0").inheritIO().start().waitFor();
            } else {
                new ProcessBuilder("stty", "sane").inheritIO().start().waitFor();
            }
        } catch (Exception e) {
            // ignore
        }
    }

    public static void main(String[] args) throws Exception {

        setRawMode(true);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> setRawMode(false)));

        File currentDirectory = new File(System.getProperty("user.dir"));

        while (true) {

            System.out.print("$ ");
            System.out.flush();

            StringBuilder buffer = new StringBuilder();

            while (true) {
                int ch = System.in.read();

                if (ch == -1) {
                    // EOF
                    System.out.println();
                    setRawMode(false);
                    System.exit(0);
                }

                if (ch == '\t') {
                    String current = buffer.toString();
                    String[] builtins = { "echo", "exit", "type", "pwd", "cd", "jobs" };
                    boolean matched = false;
                    for (String cmd : builtins) {
                        if (cmd.startsWith(current) && !cmd.equals(current)) {
                            String completion = cmd.substring(current.length());
                            buffer.append(completion).append(" ");
                            System.out.print(completion + " ");
                            System.out.flush();
                            matched = true;
                            break;
                        }
                    }
                    if (!matched) {
                        // Also try external executables
                        File execMatch = findExecutableWithPrefix(current);
                        if (execMatch != null) {
                            String completion = execMatch.getName().substring(current.length());
                            buffer.append(completion).append(" ");
                            System.out.print(completion + " ");
                            System.out.flush();
                        } else {
                            // Ring bell
                            System.out.print("\007");
                            System.out.flush();
                        }
                    }
                    continue;
                }

                // Enter key
                if (ch == '\r' || ch == '\n') {
                    System.out.println();
                    System.out.flush();
                    break;
                }

                // Handle backspace (127 or 8)
                if (ch == 127 || ch == 8) {
                    if (buffer.length() > 0) {
                        buffer.deleteCharAt(buffer.length() - 1);
                        System.out.print("\b \b");
                        System.out.flush();
                    }
                    continue;
                }

                buffer.append((char) ch);
                System.out.print((char) ch);
                System.out.flush();
            }

            String input = buffer.toString();

            ParsedCommand parsedCommand = parseCommand(input);
            CommandWithRedirect commandWithRedirect = parseRedirect(parsedCommand);
            List<String> commandArguments = new ArrayList<>(commandWithRedirect.arguments);
            List<Boolean> commandTokenHasSyntaxFlags = new ArrayList<>(commandWithRedirect.tokenHasSyntaxFlags);
            String stdoutRedirectTarget = commandWithRedirect.stdoutRedirectTarget;
            boolean stdoutAppend = commandWithRedirect.stdoutAppend;
            String stderrRedirectTarget = commandWithRedirect.stderrRedirectTarget;
            boolean stderrAppend = commandWithRedirect.stderrAppend;
            boolean runInBackground = false;

            if (!commandArguments.isEmpty() && commandArguments.get(0).equals("exit")) {
                setRawMode(false);
                break;
            }

            if (!commandArguments.isEmpty()) {
                int lastIndex = commandArguments.size() - 1;
                if (commandArguments.get(lastIndex).equals("&") && !commandTokenHasSyntaxFlags.get(lastIndex)) {
                    commandArguments.remove(lastIndex);
                    commandTokenHasSyntaxFlags.remove(lastIndex);
                    runInBackground = true;
                }
            }

            PrintStream outputStream = stdoutRedirectTarget != null
                    ? openRedirectStream(stdoutRedirectTarget, stdoutAppend)
                    : System.out;
            PrintStream errorStream = stderrRedirectTarget != null
                    ? openRedirectStream(stderrRedirectTarget, stderrAppend)
                    : System.err;

            List<List<String>> pipelineStages = splitPipeline(commandArguments, commandTokenHasSyntaxFlags);

            if (pipelineStages.size() > 1) {
                executeMultiStagePipeline(pipelineStages, outputStream, errorStream, currentDirectory);
            } else if (!commandArguments.isEmpty() && commandArguments.get(0).equals("echo")) {
                if (commandArguments.size() > 1) {
                    outputStream.println(String.join(" ", commandArguments.subList(1, commandArguments.size())));
                } else {
                    outputStream.println();
                }
            } else if (!commandArguments.isEmpty() && commandArguments.get(0).equals("cd")) {
                if (commandArguments.size() > 1) {
                    String path = commandArguments.get(1);
                    String resolvedPath = path;

                    if (path.equals("~")) {
                        resolvedPath = System.getenv("HOME");
                    }

                    File target = new File(resolvedPath);
                    if (!target.isAbsolute()) {
                        target = new File(currentDirectory, resolvedPath);
                    }

                    if (target.exists() && target.isDirectory()) {
                        currentDirectory = target.getCanonicalFile();
                    } else {
                        errorStream.println("cd: " + path + ": No such file or directory");
                    }
                }
            } else if (!commandArguments.isEmpty() && commandArguments.get(0).equals("pwd")) {
                outputStream.println(currentDirectory.getAbsolutePath());
            } else if (!commandArguments.isEmpty() && commandArguments.get(0).equals("type")) {
                String command = commandArguments.size() > 1 ? commandArguments.get(1) : "";
                if (isBuiltIn(command)) {
                    outputStream.println(command + " is a shell builtin");
                } else {
                    File executable = findExecutable(command);
                    if (executable != null) {
                        outputStream.println(command + " is " + executable.getAbsolutePath());
                    } else {
                        outputStream.println(command + ": not found");
                    }
                }
            } else if (!commandArguments.isEmpty() && commandArguments.get(0).equals("jobs")) {
                // Print all background jobs and reap completed ones
                List<Job> snapshot = new ArrayList<>(backgroundJobs);
                List<Job> toReap = new ArrayList<>();
                for (int jobIndex = 0; jobIndex < snapshot.size(); jobIndex++) {
                    Job job = snapshot.get(jobIndex);
                    String jobMarker = getJobMarker(jobIndex, snapshot.size());
                    boolean running = job.process.isAlive();
                    String status = running ? "Running" : "Done";
                    outputStream.println(String.format("[%d]%s  %-24s %s", job.jobNumber, jobMarker, status, job.command));
                    if (!running) {
                        toReap.add(job);
                    }
                }
                backgroundJobs.removeAll(toReap);
            } else {
                String[] parts = commandArguments.toArray(new String[0]);
                File executable = parts.length > 0 ? findExecutable(parts[0]) : null;

                if (executable != null) {
                    ProcessBuilder pb = new ProcessBuilder(parts);
                    pb.directory(currentDirectory);

                    if (stdoutRedirectTarget != null) {
                        if (stdoutAppend) {
                            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(new File(stdoutRedirectTarget)));
                        } else {
                            pb.redirectOutput(new File(stdoutRedirectTarget));
                        }
                    } else {
                        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                    }

                    if (stderrRedirectTarget != null) {
                        if (stderrAppend) {
                            pb.redirectError(ProcessBuilder.Redirect.appendTo(new File(stderrRedirectTarget)));
                        } else {
                            pb.redirectError(new File(stderrRedirectTarget));
                        }
                    } else {
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    }

                    Process process = pb.start();

                    if (runInBackground) {
                        int jobNumber = nextJobNumber();
                        String backgroundCommand = String.join(" ", commandArguments);
                        backgroundJobs.add(new Job(jobNumber, process.pid(), process, backgroundCommand));
                        System.out.println("[" + jobNumber + "] " + process.pid());
                    } else {
                        process.waitFor();
                    }
                } else {
                    errorStream.println(input + ": command not found");
                }
            }

            if (outputStream != System.out) {
                outputStream.close();
            }

            if (errorStream != System.err && errorStream != outputStream) {
                errorStream.close();
            }

            reapCompletedJobs(System.out);
        }
    }
}