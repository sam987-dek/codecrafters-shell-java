import java.util.*;
import java.io.*;

public class Main {

    public static void main(String[] args) throws Exception {

        Scanner scanner = new Scanner(System.in);
        String currentDirectory = System.getProperty("user.dir");

        while (true) {

            System.out.print("$ ");
            String userInput = scanner.nextLine();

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

                List<String> tokens = parseCommand(userInput);

                StringBuilder output = new StringBuilder();

                for (int i = 1; i < tokens.size(); i++) {
                    if (i > 1) {
                        output.append(" ");
                    }
                    output.append(tokens.get(i));
                }

                System.out.println(output);
            }

            else if (userInput.startsWith("type ")) {

                String command = userInput.substring(5);

                if (command.equals("echo")
                        || command.equals("exit")
                        || command.equals("type")
                        || command.equals("pwd")
                        || command.equals("cd")) {

                    System.out.println(command + " is a shell builtin");
                }
                else {

                    String executablePath = findExecutable(command);

                    if (executablePath != null) {
                        System.out.println(command + " is " + executablePath);
                    } else {
                        System.out.println(command + ": not found");
                    }
                }
            }

            else {

                List<String> parts = parseCommand(userInput);
                String command = parts.get(0);

                String executablePath = findExecutable(command);

                if (executablePath != null) {

                    ProcessBuilder processBuilder =
                            new ProcessBuilder(parts);

                    processBuilder.directory(new File(currentDirectory));

                    Process process = processBuilder.start();

                    BufferedReader reader =
                            new BufferedReader(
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
}