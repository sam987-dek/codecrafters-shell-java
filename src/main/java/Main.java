import java.util.*;
import java.io.*;

public class Main {

    static class Job {
        int id;
        Process process;
        String command;

        Job(int id, Process process, String command) {
            this.id = id;
            this.process = process;
            this.command = command;
        }
    }

    public static void main(String[] args) throws Exception {

        // NOTE:
        // Stage #QP2 and later completion stages cannot be passed with Scanner.
        // Scanner only delivers input after Enter is pressed, while CodeCrafters
        // sends TAB before Enter and expects the shell to react immediately.
        // The input loop must be rewritten to read characters directly from
        // System.in and handle '\t' events.
        InputStream input = System.in;
        String currentDirectory = System.getProperty("user.dir");
        List<Job> jobs = new ArrayList<>();
        int nextJobId = 1;

        while (true) {

            System.out.print("$ ");
            String userInput = readInputLine(input);

            String stdoutRedirectFile = null;
            String stderrRedirectFile = null;
            boolean redirectStdout = false;
            boolean redirectStderr = false;
            boolean appendStdout = false;
            boolean appendStderr = false;

            List<String> parsedInput = parseCommand(userInput);

            if (userInput.contains("|")) {
                int pipePos = userInput.indexOf('|');

                String leftPart = userInput.substring(0, pipePos).trim();
                String rightPart = userInput.substring(pipePos + 1).trim();

                List<String> leftCmd = parseCommand(leftPart);
                List<String> rightCmd = parseCommand(rightPart);

                try {
                    ProcessBuilder pb1 = new ProcessBuilder(leftCmd);
                    pb1.directory(new File(currentDirectory));

                    ProcessBuilder pb2 = new ProcessBuilder(rightCmd);
                    pb2.directory(new File(currentDirectory));

                    Process p1 = pb1.start();
                    Process p2 = pb2.start();

                    Thread forwarder = new Thread(() -> {
                        try (
                            InputStream in = p1.getInputStream();
                            OutputStream out = p2.getOutputStream()
                        ) {
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = in.read(buf)) != -1) {
                                out.write(buf, 0, n);
                                out.flush();
                            }
                            out.close();
                        } catch (IOException ignored) {
                        }
                    });

                    forwarder.start();

                    Thread stderr1 = new Thread(() -> {
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(p1.getErrorStream()))) {
                            String line;
                            while ((line = br.readLine()) != null) {
                                System.err.println(line);
                            }
                        } catch (IOException ignored) {
                        }
                    });

                    Thread stderr2 = new Thread(() -> {
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(p2.getErrorStream()))) {
                            String line;
                            while ((line = br.readLine()) != null) {
                                System.err.println(line);
                            }
                        } catch (IOException ignored) {
                        }
                    });

                    stderr1.start();
                    stderr2.start();

                    try (InputStream result = p2.getInputStream()) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = result.read(buf)) != -1) {
                            System.out.write(buf, 0, n);
                            System.out.flush();
                        }
                    }

                    forwarder.join();
                    stderr1.join();
                    stderr2.join();

                    p1.waitFor();
                    p2.waitFor();
                } catch (Exception e) {
                    e.printStackTrace();
                }

                continue;
            }

            if (userInput.equals("jobs")) {
                Iterator<Job> iterator = jobs.iterator();

                while (iterator.hasNext()) {
                    Job job = iterator.next();

                    if (job.process.isAlive()) {
                        System.out.printf("[%d]+  Running                 %s &%n",
                                job.id, job.command);
                    } else {
                        System.out.printf("[%d]+  Done                    %s%n",
                                job.id, job.command);
                        iterator.remove();
                    }
                }
                continue;
            }

            for (int i = 0; i < parsedInput.size(); i++) {
                String token = parsedInput.get(i);

                if (token.equals("2>>")) {
                    redirectStderr = true;
                    appendStderr = true;
                    if (i + 1 < parsedInput.size()) {
                        stderrRedirectFile = parsedInput.get(i + 1);
                    }
                    parsedInput = new ArrayList<>(parsedInput.subList(0, i));
                    break;
                }

                if (token.equals(">>") || token.equals("1>>")) {
                    redirectStdout = true;
                    appendStdout = true;
                    if (i + 1 < parsedInput.size()) {
                        stdoutRedirectFile = parsedInput.get(i + 1);
                    }
                    parsedInput = new ArrayList<>(parsedInput.subList(0, i));
                    break;
                }

                if (token.equals(">") || token.equals("1>")) {
                    redirectStdout = true;
                    if (i + 1 < parsedInput.size()) {
                        stdoutRedirectFile = parsedInput.get(i + 1);
                    }
                    parsedInput = new ArrayList<>(parsedInput.subList(0, i));
                    break;
                }

                if (token.equals("2>")) {
                    redirectStderr = true;
                    if (i + 1 < parsedInput.size()) {
                        stderrRedirectFile = parsedInput.get(i + 1);
                    }
                    parsedInput = new ArrayList<>(parsedInput.subList(0, i));
                    break;
                }
            }

            if (userInput.equals("exit")) {
                break;
            }

            else if (userInput.startsWith("cd ")) {

                String path = userInput.substring(3).trim();

                if (path.equals("~")) {
                    currentDirectory = System.getenv("HOME");
                    continue;
                }

                File directory;

                if (path.startsWith("/")) {
                    directory = new File(path);
                } else {
                    directory = new File(currentDirectory, path);
                }

                try {

                    directory = directory.getCanonicalFile();

                    if (directory.exists() && directory.isDirectory()) {
                        currentDirectory = directory.getAbsolutePath();
                    } else {
                        System.out.println("cd: " + path + ": No such file or directory");
                    }

                } catch (IOException e) {
                    System.out.println("cd: " + path + ": No such file or directory");
                }
            }

            else if (userInput.equals("pwd")) {
                System.out.println(currentDirectory);
            }

            else if (userInput.startsWith("echo ")) {

                List<String> tokens = (redirectStdout || redirectStderr)
                        ? parsedInput
                        : parseCommand(userInput);

                StringBuilder output = new StringBuilder();

                for (int i = 1; i < tokens.size(); i++) {
                    if (i > 1) {
                        output.append(" ");
                    }
                    output.append(tokens.get(i));
                }

                if (redirectStdout && stdoutRedirectFile != null) {
                    try (PrintWriter pw = new PrintWriter(new FileWriter(stdoutRedirectFile, appendStdout))) {
                        pw.println(output);
                    }
                } else if (redirectStderr && stderrRedirectFile != null) {
                    System.out.println(output);
                    new PrintWriter(new FileWriter(stderrRedirectFile)).close();
                } else {
                    System.out.println(output);
                }
            }

            else if (userInput.startsWith("type ")) {

                String command = userInput.substring(5);

                if (command.equals("echo")
                        || command.equals("exit")
                        || command.equals("type")
                        || command.equals("pwd")
                        || command.equals("cd")) {

                    System.out.println(command + " is a shell builtin");
                } else {

                    String executablePath = findExecutable(command);

                    if (executablePath != null) {
                        System.out.println(command + " is " + executablePath);
                    } else {
                        System.out.println(command + ": not found");
                    }
                }
            }

            else {

                List<String> parts = (redirectStdout || redirectStderr)
                        ? parsedInput
                        : parseCommand(userInput);
                if (parts.isEmpty()) {
                    continue;
                }
                String command = parts.get(0);

                boolean background = false;
                if (!parts.isEmpty() && parts.get(parts.size() - 1).equals("&")) {
                    background = true;
                    parts = new ArrayList<>(parts.subList(0, parts.size() - 1));
                }

                String executablePath = findExecutable(command);

                if (executablePath != null) {

                    ProcessBuilder processBuilder = new ProcessBuilder(parts);

                    processBuilder.directory(new File(currentDirectory));

                    Process process = processBuilder.start();

                    if (background) {
                        Job job = new Job(nextJobId++, process, String.join(" ", parts));
                        jobs.add(job);
                        System.out.println("[" + job.id + "] " + process.pid());
                        continue;
                    }

                    if (redirectStdout && stdoutRedirectFile != null) {
                        try (InputStream is = process.getInputStream();
                                FileOutputStream fos = new FileOutputStream(stdoutRedirectFile, appendStdout)) {

                            byte[] buffer = new byte[8192];
                            int len;
                            while ((len = is.read(buffer)) != -1) {
                                fos.write(buffer, 0, len);
                            }
                        }

                        BufferedReader errReader = new BufferedReader(
                                new InputStreamReader(process.getErrorStream()));

                        String errLine;
                        while ((errLine = errReader.readLine()) != null) {
                            System.out.println(errLine);
                        }

                        process.waitFor();
                        continue;
                    }

                    if (redirectStderr && stderrRedirectFile != null) {
                        try (InputStream es = process.getErrorStream();
                                FileOutputStream fos = new FileOutputStream(stderrRedirectFile, appendStderr)) {

                            byte[] buffer = new byte[8192];
                            int len;
                            while ((len = es.read(buffer)) != -1) {
                                fos.write(buffer, 0, len);
                            }
                        }

                        BufferedReader outReader = new BufferedReader(
                                new InputStreamReader(process.getInputStream()));

                        String outLine;
                        while ((outLine = outReader.readLine()) != null) {
                            System.out.println(outLine);
                        }

                        process.waitFor();
                        continue;
                    }

                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(
                                    process.getInputStream()));

                    String line;

                    while ((line = reader.readLine()) != null) {
                        System.out.println(line);
                    }

                    process.waitFor();

                } else {
                    System.out.println(userInput + ": command not found");
                }
            }
        }
    }

    private static String findExecutable(String command) {

        String pathEnv = System.getenv("PATH");

        if (pathEnv == null) {
            return null;
        }

        String[] paths = pathEnv.split(File.pathSeparator);

        for (String path : paths) {

            File file = new File(path, command);

            if (file.exists() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }

        return null;
    }

    private static List<String> parseCommand(String input) {

        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;

        for (int i = 0; i < input.length(); i++) {

            char c = input.charAt(i);

            if (!inSingleQuotes && !inDoubleQuotes && c == '&') {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                tokens.add("&");
                continue;
            }

            if (!inSingleQuotes && !inDoubleQuotes && c == '|') {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                tokens.add("|");
                continue;
            }

            if (!inSingleQuotes && !inDoubleQuotes && c == '2' && i + 2 < input.length()
                    && input.charAt(i + 1) == '>' && input.charAt(i + 2) == '>') {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                tokens.add("2>>");
                i += 2;
                continue;
            }

            if (!inSingleQuotes && !inDoubleQuotes && c == '1' && i + 2 < input.length() && input.charAt(i + 1) == '>'
                    && input.charAt(i + 2) == '>') {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                tokens.add("1>>");
                i += 2;
                continue;
            }

            if (!inSingleQuotes && !inDoubleQuotes && c == '>' && i + 1 < input.length()
                    && input.charAt(i + 1) == '>') {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                tokens.add(">>");
                i++;
                continue;
            }

            if (!inSingleQuotes && !inDoubleQuotes && c == '1' && i + 1 < input.length()
                    && input.charAt(i + 1) == '>') {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                tokens.add("1>");
                i++;
                continue;
            }

            if (!inSingleQuotes && !inDoubleQuotes && c == '2' && i + 1 < input.length()
                    && input.charAt(i + 1) == '>') {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                tokens.add("2>");
                i++;
                continue;
            }

            if (!inSingleQuotes && !inDoubleQuotes && c == '>') {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                tokens.add(">");
                continue;
            }

            // Backslashes inside double quotes
            if (c == '\\' && inDoubleQuotes) {
                if (i + 1 < input.length()) {
                    char next = input.charAt(i + 1);

                    if (next == '\\' || next == '"' || next == '$') {
                        current.append(next);
                        i++;
                        continue;
                    }
                }

                current.append('\\');
                continue;
            }

            // Backslashes outside quotes
            if (c == '\\' && !inSingleQuotes && !inDoubleQuotes) {
                if (i + 1 < input.length()) {
                    current.append(input.charAt(i + 1));
                    i++;
                }
                continue;
            }

            if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
                continue;
            }

            if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
                continue;
            }

            if (Character.isWhitespace(c) && !inSingleQuotes && !inDoubleQuotes) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }

        if (current.length() > 0) {
            tokens.add(current.toString());
        }

        return tokens;
    }

    private static String readInputLine(InputStream input) throws IOException {

        StringBuilder buffer = new StringBuilder();
        while (true) {
            int ch = input.read();

            if (ch == -1) {
                return buffer.toString();
            }

            if (ch == 9) {

                String text = buffer.toString();
                String completion = null;

                if ("echo".startsWith(text))
                    completion = "echo ";
                else if ("exit".startsWith(text))
                    completion = "exit ";
                else if ("type".startsWith(text))
                    completion = "type ";
                else if ("pwd".startsWith(text))
                    completion = "pwd ";
                else if ("cd".startsWith(text))
                    completion = "cd ";

                if (completion != null && !completion.equals(text)) {
                    String suffix = completion.substring(text.length());
                    buffer.setLength(0);
                    buffer.append(completion);

                    System.out.print(suffix);
                    System.out.flush();
                }

                continue;
            }

            if (ch == '\n') {
                return buffer.toString();
            }

            if (ch == '\r') {
                continue;
            }

            buffer.append((char) ch);
        }
    }
}